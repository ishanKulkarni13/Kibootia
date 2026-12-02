package com.kibootia.backend.platform.ratelimit;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A kind of sensitive action the in-app limiter protects (API conventions, threat model). Each has its own bucket per
 * user, so a flood of one kind does not use up another's allowance. The module that performs the action declares its
 * category through a {@link RateLimitProvider}, with the default limit; deployments change it with
 * {@code kibootia.rate-limit.limits.<name>.capacity} and {@code .period} (ADR 0057).
 *
 * @param name lower-case words joined by hyphens, unique across modules
 * @param defaultCapacity how many actions a user may take in one period; also the largest burst
 * @param defaultPeriod the time in which the whole capacity refills
 */
public record RateLimitCategory(String name, int defaultCapacity, Duration defaultPeriod) {

	private static final Pattern NAME = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

	public RateLimitCategory {
		if (name == null || !NAME.matcher(name).matches()) {
			throw new IllegalArgumentException("A rate limit name is lower-case words joined by hyphens: " + name);
		}
		Objects.requireNonNull(defaultPeriod, "defaultPeriod");
		if (defaultCapacity < 1 || defaultPeriod.isZero() || defaultPeriod.isNegative()) {
			throw new IllegalArgumentException(name + " needs a capacity of at least 1 and a positive period");
		}
	}

}
