package com.kibootia.backend.access.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Single assignments at scope nodes (ADR 0073), in the current tenant. */
public interface AssignmentStore {

	/** Every assignment of the user, whether it counts now or not. */
	List<Assignment> ofUser(UUID userId);

	/** Every assignment made at the node itself. */
	List<Assignment> atNode(UUID node);

	Optional<Assignment> find(UUID id);

	Optional<Assignment> find(UUID userId, UUID roleId, UUID node);

	Assignment insert(UUID userId, UUID roleId, UUID node, Instant validFrom, Instant validUntil, UUID assignedBy);

	Assignment change(UUID id, Instant validFrom, Instant validUntil, Instant suspendedAt);

	void delete(UUID id);

	/** Users who hold the role for the whole organization, now and without an end date. */
	List<UUID> standingOrganizationHolders(UUID roleId);

}
