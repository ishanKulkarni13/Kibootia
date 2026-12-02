package com.kibootia.backend.audit;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * The names to show beside audit entries (ADR 0046, ADR 0057). The audit log keeps user IDs only; the module that owns
 * the accounts implements this.
 */
public interface ActorNames {

	/**
	 * The display name of each user among {@code ids} that is still held, in the caller's tenant, deleted ones included.
	 * Never an email address. A user who was erased, or never existed, is absent.
	 */
	Map<UUID, String> displayNames(Collection<UUID> ids);

}
