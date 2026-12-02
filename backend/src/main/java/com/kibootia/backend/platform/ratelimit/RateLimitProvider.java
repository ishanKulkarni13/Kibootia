package com.kibootia.backend.platform.ratelimit;

import java.util.List;

/** A module's rate limit categories, collected by the {@link RateLimiter} at startup (ADR 0057). */
public interface RateLimitProvider {

	List<RateLimitCategory> categories();

}
