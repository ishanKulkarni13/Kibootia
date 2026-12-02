package com.kibootia.backend.identity;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.ratelimit.RateLimitCategory;
import com.kibootia.backend.platform.ratelimit.RateLimitProvider;

/** The rate limits of the identity module (ADR 0057). */
@Component
public class IdentityRateLimits implements RateLimitProvider {

	/** Inviting users: each one sends an email through Keycloak. */
	public static final RateLimitCategory INVITATIONS = new RateLimitCategory("invitations", 20, Duration.ofHours(1));

	/** Asking for the verification email again. */
	public static final RateLimitCategory VERIFICATION_RESEND = new RateLimitCategory("verification-resend", 3,
			Duration.ofHours(1));

	@Override
	public List<RateLimitCategory> categories() {
		return List.of(INVITATIONS, VERIFICATION_RESEND);
	}

}
