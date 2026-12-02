package com.kibootia.backend.access.application;

import java.util.Collection;
import java.util.UUID;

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

	Administrators(RoleStore roles, BuiltInRoles builtIns, Authorization authorization) {
		this.roles = roles;
		this.builtIns = builtIns;
		this.authorization = authorization;
	}

	/** Locks the administrator role until the transaction ends. */
	void lock() {
		this.roles.lock(this.builtIns.admin().id());
	}

	boolean isAdministrator(UUID userId) {
		return this.roles.roleIdsOf(userId).contains(this.builtIns.admin().id());
	}

	boolean callerIsAdministrator() {
		return isAdministrator(this.authorization.currentUserId());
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
