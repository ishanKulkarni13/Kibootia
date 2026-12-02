package com.kibootia.backend.access;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.ratelimit.RateLimitCategory;
import com.kibootia.backend.platform.ratelimit.RateLimitProvider;

/** The rate limit of administration (ADR 0057): changes to roles, assignments and accounts share one allowance. */
@Component
public class AccessRateLimits implements RateLimitProvider {

	/** Administrative changes to users, roles and assignments. */
	public static final RateLimitCategory ADMIN_ACTIONS = new RateLimitCategory("admin-actions", 120,
			Duration.ofMinutes(1));

	@Override
	public List<RateLimitCategory> categories() {
		return List.of(ADMIN_ACTIONS);
	}

}
