package com.kibootia.backend.access;

import java.util.Collection;
import java.util.UUID;

/**
 * What {@code access} needs to know about user accounts, which another module owns (ADR 0057): whether there is someone
 * to give a role to, and whether an administrator who can still sign in remains. {@code identity} implements it. Both
 * answer for the caller's tenant, from the current data, inside the caller's transaction.
 */
public interface UserAccounts {

	/** Whether there is an account with this ID that has not been deleted. */
	boolean exists(UUID userId);

	/** Whether at least one of the users can use the application now: accepted, not disabled and not deleted. */
	boolean anyCanSignIn(Collection<UUID> userIds);

}
