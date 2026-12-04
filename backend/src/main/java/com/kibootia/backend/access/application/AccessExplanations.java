package com.kibootia.backend.access.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.kibootia.backend.access.AccessPermissions;
import com.kibootia.backend.access.UserAccounts;
import com.kibootia.backend.access.domain.DefaultDecisionPoint;
import com.kibootia.backend.access.domain.HeldGrant;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.access.domain.PermissionSource;
import com.kibootia.backend.access.domain.ScopeLink;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.errors.ApiFieldError;
import com.kibootia.backend.platform.errors.ProblemCodes;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * Why a user has, or does not have, an action at a place: every role of theirs that says something about it, and whether
 * it counts there now (ADR 0073). It explains grants only: rules a module or a policy adds, and the state of the
 * account, can still refuse.
 */
@Service
public class AccessExplanations {

	/** Why a source does or does not count. */
	public enum Status {

		APPLIES, DOES_NOT_REACH, NOT_STARTED, ENDED, SUSPENDED, SWITCHED_OFF

	}

	/** One grant of one role the user holds at one place. */
	public record Source(UUID assignmentId, UUID roleId, String roleName, UUID scopeId, Grant grant, Status status) {
	}

	public record Explanation(String action, UUID scopeId, List<Source> sources) {
	}

	private final AssignmentStore assignments;

	private final RoleStore roles;

	private final ScopeStore scopes;

	private final PermissionSource source;

	private final PermissionRegistry registry;

	private final UserAccounts users;

	private final Authorization authorization;

	private final AccessProperties properties;

	private final Clock clock;

	AccessExplanations(AssignmentStore assignments, RoleStore roles, ScopeStore scopes, PermissionSource source,
			PermissionRegistry registry, UserAccounts users, Authorization authorization, AccessProperties properties,
			Clock clock) {
		this.assignments = assignments;
		this.roles = roles;
		this.scopes = scopes;
		this.source = source;
		this.registry = registry;
		this.users = users;
		this.authorization = authorization;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * The sources for the action at {@code node}; null means the whole organization. Someone who may view roles only at
	 * part of the organization is told about what is held at the node or above it, not about places elsewhere.
	 */
	@Transactional(readOnly = true)
	public Explanation explain(UUID userId, String action, UUID node) {
		UUID organization = TenantContext.require();
		UUID target = (node == null) ? organization : node;
		this.authorization.requireIn(AccessPermissions.VIEW_ROLES, target);
		if (!this.registry.isRegistered(action)) {
			throw ApiException.invalid(ProblemCodes.VALIDATION_FAILED, "The request contains invalid fields.",
					List.of(new ApiFieldError("action", "unknown_action", "There is no such permission")));
		}
		if (!this.users.exists(userId)) {
			throw ApiException.notFound(RoleAssignmentService.USER_NOT_FOUND, "There is no user with that ID.");
		}
		boolean everything = this.authorization.can(AccessPermissions.VIEW_ROLES);
		Set<UUID> above = this.source.ancestorsOf(organization, Set.of(target))
			.stream()
			.map(ScopeLink::ancestor)
			.collect(Collectors.toSet());
		Instant now = this.clock.instant();
		List<Source> sources = new ArrayList<>();
		for (Assignment assignment : this.assignments.ofUser(userId)) {
			boolean wholeOrganization = assignment.node().equals(organization);
			if (!everything && !wholeOrganization && !above.contains(assignment.node())) {
				continue;
			}
			Role role = this.roles.find(assignment.roleId()).orElse(null);
			if (role == null) {
				continue;
			}
			for (Grant grant : role.grants()) {
				if (!grant.action().equals(action) || !this.registry.isValid(grant)) {
					continue;
				}
				HeldGrant held = wholeOrganization ? HeldGrant.forTheOrganization(grant)
						: new HeldGrant(grant, assignment.node(),
								this.scopes.find(assignment.node()).map(ScopeNode::type).orElse(null));
				sources.add(new Source(assignment.id(), role.id(), role.name(), assignment.node(), grant,
						status(assignment, held, action, target, now)));
			}
		}
		return new Explanation(action, target, sources);
	}

	private Status status(Assignment assignment, HeldGrant held, String action, UUID target, Instant now) {
		if (assignment.suspendedAt() != null) {
			return Status.SUSPENDED;
		}
		if (assignment.validFrom() != null && assignment.validFrom().isAfter(now)) {
			return Status.NOT_STARTED;
		}
		if (!assignment.inForce(now)) {
			return Status.ENDED;
		}
		if (!held.isForTheOrganization()) {
			if (this.scopes.find(held.node()).isEmpty()) {
				return Status.DOES_NOT_REACH;
			}
			if (!this.properties.scopesEnabled() && held.grant().allows()) {
				return Status.SWITCHED_OFF;
			}
			// A resource type that does not lie in places is reached by roles for the whole organization only.
			if (this.registry.isOnRecord(action) && !this.registry.isScopedAction(action)) {
				return Status.DOES_NOT_REACH;
			}
		}
		DefaultDecisionPoint rules = new DefaultDecisionPoint(this.registry, this.source, List.of());
		return rules.appliesAt(TenantContext.require(), held, action, target) ? Status.APPLIES : Status.DOES_NOT_REACH;
	}

}
