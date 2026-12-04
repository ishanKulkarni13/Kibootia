package com.kibootia.backend.access.application;

import java.util.Collection;
import java.util.Set;

import org.springframework.security.access.AccessDeniedException;

import com.kibootia.backend.platform.authorization.AccessFilter;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * The "only what you hold" rule (ADR 0054, rule 7), shared by role editing and role assignment: a principal can put a
 * grant into a role, or give a role to someone, only if they hold every allow it carries, at least as far as it
 * reaches. Holding {@code notes.notes.update} for one's own notes does not let anyone grant it for everyone's. A deny
 * is checked the same way (ADR 0071): it reaches every record, so only someone who holds the action for every record
 * can impose it or lift it. The same rule applies to what is taken away.
 *
 * <p>Package-private on purpose: callers are use cases that also check their own permission directly, which is what
 * architecture rule 7 sees.
 */
final class Grantable {

	private Grantable() {
	}

	static void requireHeld(Authorization authorization, Holdings holdings, Collection<Grant> grants) {
		for (Grant grant : grants) {
			// Refuses when the caller may not perform the action at all, module rules included.
			AccessFilter held = authorization.requireFilter(grant.action());
			// A filter limited to scope nodes does not say what is held for the whole organization; the grants do.
			if (!held.isEverything()
					&& !covers(holdings.heldAt(authorization.currentUserId(), grant.action(), TenantContext.require(), false),
							grant.reach())) {
				throw new AccessDeniedException(
						"Not allowed to give or take away " + grant.describe() + " beyond one's own reach");
			}
		}
	}

	static boolean covers(Set<Reach> held, Reach wanted) {
		return held.stream().anyMatch((reach) -> reach.covers(wanted));
	}

}
