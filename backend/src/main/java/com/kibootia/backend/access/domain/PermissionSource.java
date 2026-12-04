package com.kibootia.backend.access.domain;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.kibootia.backend.platform.authorization.Principal;

/**
 * Where a user's grants come from: the roles stored in the database, read by one indexed query per call so a change
 * applies on the next request on any instance (ADR 0044). Grants that no longer fit the declarations (an action a
 * removed module declared) are left out by the implementation, and so are assignments that are not valid at this moment.
 *
 * <p>The two scope questions are asked only about records that lie in scope nodes.
 */
public interface PermissionSource {

	Set<HeldGrant> grantsOf(Principal.User user);

	/** Every ancestor of each of these nodes, the node itself included, in one query. */
	default List<ScopeLink> ancestorsOf(UUID tenantId, Set<UUID> nodes) {
		return List.of();
	}

	/** Whether the node exists in the tenant and has not been deleted: nothing new is put into a deleted one. */
	default boolean isLive(UUID tenantId, UUID node) {
		return true;
	}

	/** Whether any node of the tenant does not inherit from above. */
	default boolean hasSealedNodes(UUID tenantId) {
		return false;
	}

}
