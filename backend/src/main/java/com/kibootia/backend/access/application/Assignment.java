package com.kibootia.backend.access.application;

import java.time.Instant;
import java.util.UUID;

/**
 * One role given to one user at one place, possibly for a period (ADR 0073).
 *
 * @param node the scope node; the tenant's ID for the whole organization
 * @param validFrom when it starts to count, or null for at once
 * @param validUntil when it stops counting, or null for never
 * @param suspendedAt when it was suspended, or null
 * @param assignedBy who gave it
 */
public record Assignment(UUID id, UUID userId, UUID roleId, UUID node, Instant validFrom, Instant validUntil,
		Instant suspendedAt, Instant assignedAt, UUID assignedBy) {

	/** Whether the assignment counts at that moment: the rule the decision point applies (ADR 0073). */
	public boolean inForce(Instant now) {
		return this.suspendedAt == null && (this.validFrom == null || !this.validFrom.isAfter(now))
				&& (this.validUntil == null || this.validUntil.isAfter(now));
	}

	/** Whether it counts now and will until somebody changes it. */
	public boolean standing(Instant now) {
		return inForce(now) && this.validUntil == null;
	}

}
