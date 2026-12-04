package com.kibootia.backend.access.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.kibootia.backend.access.AccessPermissions;
import com.kibootia.backend.access.AccessRateLimits;
import com.kibootia.backend.access.RoleAssignments;
import com.kibootia.backend.access.UserAccounts;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.audit.AuditEntry;
import com.kibootia.backend.audit.AuditLog;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.ratelimit.RateLimiter;
import com.kibootia.backend.platform.tenancy.TenantContext;
import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.errors.ApiFieldError;
import com.kibootia.backend.platform.errors.ProblemCodes;

/**
 * Single assignments: a role given to a user at a scope node, for a period (ADR 0073). Whoever may assign roles at a
 * node, or above it, may work with the assignments there, within three rules that match the ones for the whole
 * organization (ADR 0054, ADR 0071):
 *
 * <ul>
 * <li>what is given must be held at that node or above, and taking away is checked like giving, except that an
 * administrator of the node may always narrow;</li>
 * <li>only an administrator of the node gives or takes the administrator role, or touches the roles of someone who is an
 * administrator, and then must also be one wherever that person is;</li>
 * <li>an organization keeps one administrator who has no end date and can sign in.</li>
 * </ul>
 */
@Service
public class AssignmentService {

	public static final String ASSIGNMENT_NOT_FOUND = "access.assignment_not_found";

	public static final String ASSIGNMENT_EXISTS = "access.assignment_exists";

	public static final String SCOPES_DISABLED = "access.scopes_disabled";

	private final AssignmentStore assignments;

	private final RoleStore roles;

	private final ScopeStore scopes;

	private final Holdings holdings;

	private final Administrators administrators;

	private final RoleAssignments lifecycle;

	private final PermissionRegistry registry;

	private final UserAccounts users;

	private final Authorization authorization;

	private final AuditLog auditLog;

	private final RateLimiter rateLimiter;

	private final AccessProperties properties;

	private final Clock clock;

	AssignmentService(AssignmentStore assignments, RoleStore roles, ScopeStore scopes, Holdings holdings,
			Administrators administrators, RoleAssignments lifecycle, PermissionRegistry registry, UserAccounts users,
			Authorization authorization, AuditLog auditLog, RateLimiter rateLimiter, AccessProperties properties,
			Clock clock) {
		this.assignments = assignments;
		this.roles = roles;
		this.scopes = scopes;
		this.holdings = holdings;
		this.administrators = administrators;
		this.lifecycle = lifecycle;
		this.registry = registry;
		this.users = users;
		this.authorization = authorization;
		this.auditLog = auditLog;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.clock = clock;
	}

	/** The assignments of a user that the caller may see: all of them, or those at nodes the caller may view. */
	@Transactional(readOnly = true)
	public List<Assignment> ofUser(UUID userId) {
		this.authorization.requireVerified();
		boolean all = this.authorization.can(AccessPermissions.VIEW_ROLES);
		List<Assignment> found = this.assignments.ofUser(userId);
		if (all) {
			requireExistingUser(userId);
			return found;
		}
		List<Assignment> visible = found.stream()
			.filter((assignment) -> this.authorization.canIn(AccessPermissions.VIEW_ROLES, assignment.node()))
			.toList();
		if (visible.isEmpty()) {
			throw new AccessDeniedException("Not allowed: " + AccessPermissions.VIEW_ROLES);
		}
		return visible;
	}

	/** Who holds which role at the node itself. */
	@Transactional(readOnly = true)
	public List<Assignment> atNode(UUID node) {
		this.authorization.requireIn(AccessPermissions.VIEW_ROLES, node);
		return this.assignments.atNode(node);
	}

	/** Gives a role at a node. {@code node} null means the whole organization. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Assignment create(UUID userId, UUID roleId, UUID node, Instant validFrom, Instant validUntil) {
		UUID organization = TenantContext.require();
		UUID target = (node == null) ? organization : node;
		this.authorization.requireIn(AccessPermissions.ASSIGN_ROLES, target);
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		if (!target.equals(organization)) {
			if (!this.properties.scopesEnabled()) {
				throw ApiException.conflict(SCOPES_DISABLED, "Roles cannot be given at a part of the organization here.");
			}
			if (this.scopes.find(target).isEmpty()) {
				throw invalid("scopeId", "unknown_scope", "There is no such place");
			}
		}
		requireExistingUser(userId);
		this.administrators.lock();
		if (!this.roles.lock(roleId)) {
			throw invalid("roleId", "unknown_role", "There is no such role");
		}
		Role role = this.roles.find(roleId).orElseThrow();
		requireValidPeriod(validFrom, validUntil);
		requireAdministratorRule(role, userId, target);
		requireHeld(role, target);
		if (this.assignments.find(userId, roleId, target).isPresent()) {
			throw ApiException.conflict(ASSIGNMENT_EXISTS,
					"The user already has this role there. Change that assignment instead.");
		}
		Assignment created = this.assignments.insert(userId, roleId, target, validFrom, validUntil,
				this.authorization.currentUserId());
		record("access.assignment.created", role, created);
		return created;
	}

	/** Renews, shortens, suspends or resumes an assignment. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Assignment change(UUID assignmentId, Instant validFrom, Instant validUntil, boolean suspended) {
		this.authorization.requireVerified();
		Assignment current = this.assignments.find(assignmentId).orElseThrow(AssignmentService::notFound);
		// Who may not assign roles there gets the same answer as for an assignment that does not exist.
		if (!this.authorization.canIn(AccessPermissions.ASSIGN_ROLES, current.node())) {
			throw notFound();
		}
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		this.administrators.lock();
		Role role = this.roles.find(current.roleId()).orElseThrow(AssignmentService::notFound);
		Instant now = this.clock.instant();
		Instant suspendedAt = !suspended ? null : (current.suspendedAt() != null) ? current.suspendedAt() : now;
		if (validFrom != null && validUntil != null && !validUntil.isAfter(validFrom)) {
			throw invalid("validUntil", "before_start", "must be later than validFrom");
		}
		Assignment wanted = new Assignment(current.id(), current.userId(), current.roleId(), current.node(), validFrom,
				validUntil, suspendedAt, current.assignedAt(), current.assignedBy());
		requireAdministratorRule(role, current.userId(), current.node());
		if (!(this.administrators.callerAdministers(current.node()) && narrows(current, wanted))) {
			requireHeld(role, current.node());
		}
		keepOneAdministrator(role, current, wanted.standing(now));
		Assignment changed = this.assignments.change(assignmentId, validFrom, validUntil, suspendedAt);
		record("access.assignment.changed", role, changed);
		return changed;
	}

	/** Takes the role away at that node. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void remove(UUID assignmentId) {
		this.authorization.requireVerified();
		Assignment current = this.assignments.find(assignmentId).orElseThrow(AssignmentService::notFound);
		// Who may not assign roles there gets the same answer as for an assignment that does not exist.
		if (!this.authorization.canIn(AccessPermissions.ASSIGN_ROLES, current.node())) {
			throw notFound();
		}
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		this.administrators.lock();
		Role role = this.roles.find(current.roleId()).orElseThrow(AssignmentService::notFound);
		requireAdministratorRule(role, current.userId(), current.node());
		if (!this.administrators.callerAdministers(current.node())) {
			requireHeld(role, current.node());
		}
		keepOneAdministrator(role, current, false);
		this.assignments.delete(assignmentId);
		record("access.assignment.removed", role, current);
	}

	// ---------------------------------------------------------------------------------------------------------------

	/** Whether the change can only take access away: suspending, or a period inside the old one. */
	private static boolean narrows(Assignment from, Assignment to) {
		if (to.suspendedAt() == null && from.suspendedAt() != null) {
			return false;
		}
		boolean startsNoEarlier = from.validFrom() == null
				|| (to.validFrom() != null && !to.validFrom().isBefore(from.validFrom()));
		boolean endsNoLater = from.validUntil() == null
				|| (to.validUntil() != null && !to.validUntil().isAfter(from.validUntil()));
		return startsNoEarlier && endsNoLater;
	}

	private void requireAdministratorRule(Role role, UUID userId, UUID node) {
		Set<UUID> administered = this.administrators.nodesAdministeredBy(userId);
		if (role.builtIn() != Role.BuiltIn.ADMIN && administered.isEmpty()) {
			return;
		}
		String refusal = "Only an administrator there can change an administrator's roles or make someone an administrator";
		if (!this.administrators.callerAdministers(node)
				|| !administered.stream().allMatch(this.administrators::callerAdministers)) {
			throw new AccessDeniedException(refusal);
		}
	}

	/** Every grant of the role, allow or deny, is held by the caller at the node, at least as far ({@link Holdings}). */
	private void requireHeld(Role role, UUID node) {
		if (role.builtIn() == Role.BuiltIn.ADMIN) {
			return;
		}
		UUID caller = this.authorization.currentUserId();
		boolean administers = this.administrators.callerAdministers(node);
		for (Grant grant : role.grants()) {
			if (!this.registry.isValid(grant)) {
				continue;
			}
			Set<Reach> held = this.holdings.heldAt(caller, grant.action(), node, administers);
			if (!Grantable.covers(held, grant.reach())) {
				throw new AccessDeniedException(
						"Not allowed to give or take away " + grant.describe() + " beyond one's own reach");
			}
		}
	}

	private void keepOneAdministrator(Role role, Assignment current, boolean staysStanding) {
		if (role.builtIn() == Role.BuiltIn.ADMIN && current.node().equals(TenantContext.require())
				&& current.standing(this.clock.instant()) && !staysStanding) {
			this.lifecycle.ensureNotLastAdministrator(current.userId());
		}
	}

	private void requireValidPeriod(Instant validFrom, Instant validUntil) {
		if (validUntil != null && !validUntil.isAfter(this.clock.instant())) {
			throw invalid("validUntil", "in_the_past", "must be in the future");
		}
		if (validFrom != null && validUntil != null && !validUntil.isAfter(validFrom)) {
			throw invalid("validUntil", "before_start", "must be later than validFrom");
		}
	}

	private void requireExistingUser(UUID userId) {
		if (!this.users.exists(userId)) {
			throw ApiException.notFound(RoleAssignmentService.USER_NOT_FOUND, "There is no user with that ID.");
		}
	}

	private void record(String action, Role role, Assignment assignment) {
		this.auditLog.record(AuditEntry.of(action, "user", assignment.userId())
			.withChange("role", role.name())
			.withChange("scope", assignment.node().toString())
			.withChange("validFrom", String.valueOf(assignment.validFrom()))
			.withChange("validUntil", String.valueOf(assignment.validUntil()))
			.withChange("suspended", String.valueOf(assignment.suspendedAt() != null)));
	}

	private static ApiException notFound() {
		return ApiException.notFound(ASSIGNMENT_NOT_FOUND, "There is no assignment with that ID.");
	}

	private static ApiException invalid(String field, String code, String message) {
		return ApiException.invalid(ProblemCodes.VALIDATION_FAILED, "The request contains invalid fields.",
				List.of(new ApiFieldError(field, code, message)));
	}

}
