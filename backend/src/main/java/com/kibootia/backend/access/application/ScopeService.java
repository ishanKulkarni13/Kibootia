package com.kibootia.backend.access.application;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.kibootia.backend.access.AccessPermissions;
import com.kibootia.backend.access.AccessRateLimits;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.audit.AuditEntry;
import com.kibootia.backend.audit.AuditLog;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.NoAuthorization;
import com.kibootia.backend.platform.authorization.ScopeType;
import com.kibootia.backend.platform.ratelimit.RateLimiter;
import com.kibootia.backend.platform.tenancy.TenantContext;
import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.errors.ApiFieldError;
import com.kibootia.backend.platform.errors.ProblemCodes;

/**
 * The tree of scope nodes (ADR 0073). Every operation is authorized at the node it touches, so whoever may manage a
 * department may arrange what is below it. Changes to the shape of the tree lock it first, so that no two of them can
 * together make a loop.
 */
@Service
public class ScopeService {

	/** How many steps below the organization a node may lie. */
	public static final int MAX_DEPTH = 32;

	public static final String NOT_FOUND = "access.scope_not_found";

	public static final String IN_USE = "access.scope_in_use";

	private final ScopeStore scopes;

	private final AssignmentStore assignments;

	private final PermissionRegistry registry;

	private final Authorization authorization;

	private final AuditLog auditLog;

	private final RateLimiter rateLimiter;

	private final AccessProperties properties;

	ScopeService(ScopeStore scopes, AssignmentStore assignments, PermissionRegistry registry,
			Authorization authorization, AuditLog auditLog, RateLimiter rateLimiter, AccessProperties properties) {
		this.scopes = scopes;
		this.assignments = assignments;
		this.registry = registry;
		this.authorization = authorization;
		this.auditLog = auditLog;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
	}

	/** Whether roles can be given at nodes in this application. */
	@NoAuthorization("a setting of the application, the same for everyone")
	public boolean enabled() {
		return this.properties.scopesEnabled();
	}

	/** The kinds of node the modules declare. */
	@NoAuthorization("declared in code, the same for everyone")
	public List<ScopeType> types() {
		return List.copyOf(this.registry.scopeTypes());
	}

	@Transactional(readOnly = true)
	public ScopeNode get(UUID id) {
		this.authorization.requireIn(AccessPermissions.VIEW_SCOPES, id);
		return this.scopes.find(id).orElseThrow(ScopeService::notFound);
	}

	/** The nodes directly under a node; {@code parentId} null means under the organization. */
	@Transactional(readOnly = true)
	public List<ScopeNode> childrenOf(UUID parentId) {
		UUID parent = (parentId == null) ? TenantContext.require() : parentId;
		this.authorization.requireIn(AccessPermissions.VIEW_SCOPES, parent);
		return this.scopes.childrenOf(parent);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public ScopeNode create(UUID parentId, String type, String name, boolean inheritsFromAbove) {
		UUID parent = (parentId == null) ? TenantContext.require() : parentId;
		this.authorization.requireIn(AccessPermissions.MANAGE_SCOPES, parent);
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		requireEnabled();
		this.scopes.lockTree();
		ScopeNode under = this.scopes.find(parent).orElseThrow(ScopeService::notFound);
		ScopeType declared = this.registry.scopeType(type)
			.orElseThrow(() -> invalid("type", "unknown_type", "No module declares this kind of place"));
		requirePlaceable(declared, under);
		if (this.scopes.depthOf(parent) + 1 > MAX_DEPTH) {
			throw invalid("parentId", "too_deep", "A place can lie at most " + MAX_DEPTH + " levels down");
		}
		ScopeNode created = this.scopes.insert(type, parent, validName(name), inheritsFromAbove,
				this.authorization.currentUserId());
		record("access.scope.created", created);
		return created;
	}

	/** Renames, moves, cuts off from above or reconnects a node. The organization itself cannot be changed. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public ScopeNode change(UUID id, long expectedVersion, String name, UUID parentId, boolean inheritsFromAbove) {
		this.authorization.requireIn(AccessPermissions.MANAGE_SCOPES, id);
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		requireEnabled();
		this.scopes.lockTree();
		ScopeNode current = changeable(id);
		UUID parent = (parentId == null) ? current.parentId() : parentId;
		if (!Objects.equals(parent, current.parentId())) {
			// Moving changes who reaches everything below: the right is needed where it comes from and where it goes.
			this.authorization.requireIn(AccessPermissions.MANAGE_SCOPES, current.parentId());
			this.authorization.requireIn(AccessPermissions.MANAGE_SCOPES, parent);
			ScopeNode under = this.scopes.find(parent).orElseThrow(ScopeService::notFound);
			if (this.scopes.isWithin(parent, id)) {
				throw invalid("parentId", "loop", "A place cannot be moved into itself or below itself");
			}
			this.registry.scopeType(current.type()).ifPresent((declared) -> requirePlaceable(declared, under));
			if (this.scopes.depthOf(parent) + 1 + this.scopes.heightOf(id) > MAX_DEPTH) {
				throw invalid("parentId", "too_deep", "A place can lie at most " + MAX_DEPTH + " levels down");
			}
		}
		ScopeNode changed = this.scopes.update(id, expectedVersion, validName(name), parent, inheritsFromAbove,
				this.authorization.currentUserId());
		record("access.scope.changed", changed);
		return changed;
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void delete(UUID id) {
		this.authorization.requireIn(AccessPermissions.MANAGE_SCOPES, id);
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		requireEnabled();
		this.scopes.lockTree();
		ScopeNode current = changeable(id);
		if (!this.scopes.childrenOf(id).isEmpty() || !this.assignments.atNode(id).isEmpty()) {
			throw ApiException.conflict(IN_USE,
					"Other places lie below this one, or roles are given at it. Move or remove them first.");
		}
		this.scopes.softDelete(id, this.authorization.currentUserId());
		record("access.scope.deleted", current);
	}

	private ScopeNode changeable(UUID id) {
		ScopeNode node = this.scopes.find(id).orElseThrow(ScopeService::notFound);
		if (node.parentId() == null) {
			throw ApiException.conflict(IN_USE, "The organization itself cannot be changed or deleted.");
		}
		return node;
	}

	private void requireEnabled() {
		if (!this.properties.scopesEnabled()) {
			throw ApiException.conflict(AssignmentService.SCOPES_DISABLED,
					"Parts of the organization are not used here.");
		}
	}

	private void requirePlaceable(ScopeType type, ScopeNode parent) {
		if (!type.parents().contains(parent.type())) {
			throw invalid("parentId", "not_allowed_here", "A " + type.name() + " cannot be placed under a " + parent.type());
		}
	}

	private static String validName(String name) {
		String stripped = (name == null) ? "" : name.strip();
		if (stripped.isEmpty() || stripped.length() > 120) {
			throw invalid("name", "invalid_format", "must be 1 to 120 characters");
		}
		return stripped;
	}

	private void record(String action, ScopeNode node) {
		this.auditLog.record(AuditEntry.of(action, "scope", node.id())
			.withChange("type", node.type())
			.withChange("parent", String.valueOf(node.parentId()))
			.withChange("inheritsFromAbove", String.valueOf(node.inheritsFromAbove())));
	}

	private static ApiException notFound() {
		return ApiException.notFound(NOT_FOUND, "There is no such place.");
	}

	private static ApiException invalid(String field, String code, String message) {
		return ApiException.invalid(ProblemCodes.VALIDATION_FAILED, "The request contains invalid fields.",
				List.of(new ApiFieldError(field, code, message)));
	}

}
