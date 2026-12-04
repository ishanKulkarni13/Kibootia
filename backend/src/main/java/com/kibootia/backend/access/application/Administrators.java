package com.kibootia.backend.access.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.authorization.Authorization;

/**
 * Who is an administrator, and the rule that only an administrator may act on one (ADR 0071). Holding a permission such
 * as {@code access.roles.assign} or {@code identity.users.disable} is not enough when the person acted on holds the
 * administrator role: otherwise a helpdesk role could demote or lock out the people it is meant to answer to.
 *
 * <p>Every check locks the administrator role first, so that "is the target an administrator" cannot change between the
 * check and the write, and so that concurrent changes take that lock in the same order.
 */
@Component
class Administrators {

	private final RoleStore roles;

	private final BuiltInRoles builtIns;

	private final Authorization authorization;

	private final AssignmentStore assignments;

	private final ScopeStore scopes;

	private final AccessProperties properties;

	private final Clock clock;

	Administrators(RoleStore roles, BuiltInRoles builtIns, Authorization authorization, AssignmentStore assignments,
			ScopeStore scopes, AccessProperties properties, Clock clock) {
		this.roles = roles;
		this.builtIns = builtIns;
		this.authorization = authorization;
		this.assignments = assignments;
		this.scopes = scopes;
		this.properties = properties;
		this.clock = clock;
	}

	/** Locks the administrator role until the transaction ends. */
	void lock() {
		this.roles.lock(this.builtIns.admin().id());
	}

	/**
	 * Whether the user holds the administrator role anywhere, in force or not: someone suspended or not yet started is
	 * still protected.
	 */
	boolean isAdministrator(UUID userId) {
		return !nodesAdministeredBy(userId).isEmpty();
	}

	/** The nodes at which the user holds the administrator role, in force or not. */
	Set<UUID> nodesAdministeredBy(UUID userId) {
		UUID admin = this.builtIns.admin().id();
		return this.assignments.ofUser(userId)
			.stream()
			.filter((assignment) -> assignment.roleId().equals(admin))
			.map(Assignment::node)
			.collect(Collectors.toSet());
	}

	/** Whether the caller is an administrator of the whole organization now. */
	boolean callerIsAdministrator() {
		return this.roles.roleIdsOf(this.authorization.currentUserId()).contains(this.builtIns.admin().id());
	}

	/** Whether the caller is an administrator at the node or above it now. */
	boolean callerAdministers(UUID node) {
		if (callerIsAdministrator()) {
			return true;
		}
		if (!this.properties.scopesEnabled()) {
			return false;
		}
		UUID admin = this.builtIns.admin().id();
		Instant now = this.clock.instant();
		return this.assignments.ofUser(this.authorization.currentUserId())
			.stream()
			.filter((assignment) -> assignment.roleId().equals(admin) && assignment.inForce(now))
			.anyMatch((assignment) -> this.scopes.isWithin(node, assignment.node()));
	}

	/** Whether any of the users holds the administrator role. */
	boolean includesAdministrator(Collection<UUID> userIds) {
		return this.roles.holdersOf(this.builtIns.admin().id()).stream().anyMatch(userIds::contains);
	}

	void requireCallerIsAdministrator(String refusal) {
		if (!callerIsAdministrator()) {
			throw new AccessDeniedException(refusal);
		}
	}

}
