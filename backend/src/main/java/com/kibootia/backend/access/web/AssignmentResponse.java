package com.kibootia.backend.access.web;

import java.time.Instant;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.kibootia.backend.access.application.Assignment;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/**
 * One assignment.
 *
 * @param scopeId where it applies; the tenant's ID means the whole organization
 * @param active whether it counts at this moment
 */
record AssignmentResponse(@Schema(requiredMode = REQUIRED) UUID id, @Schema(requiredMode = REQUIRED) UUID userId,
		@Schema(requiredMode = REQUIRED) UUID roleId, @Schema(requiredMode = REQUIRED) UUID scopeId, Instant validFrom,
		Instant validUntil, @Schema(requiredMode = REQUIRED) boolean suspended,
		@Schema(requiredMode = REQUIRED) boolean active, @Schema(requiredMode = REQUIRED) Instant assignedAt,
		@Schema(requiredMode = REQUIRED) UUID assignedBy) {

	static AssignmentResponse of(Assignment assignment, Instant now) {
		return new AssignmentResponse(assignment.id(), assignment.userId(), assignment.roleId(), assignment.node(),
				assignment.validFrom(), assignment.validUntil(), assignment.suspendedAt() != null,
				assignment.inForce(now), assignment.assignedAt(), assignment.assignedBy());
	}

}
