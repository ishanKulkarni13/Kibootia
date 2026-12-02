package com.kibootia.backend.platform.ratelimit;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Overrides for the limits modules declare, for example {@code kibootia.rate-limit.limits.invitations.capacity=5}. A
 * category that is not mentioned keeps its default; a name no module declares stops the application, so a typo is found.
 *
 * @param limits the overridden limits by category name
 */
@ConfigurationProperties("kibootia.rate-limit")
public record RateLimitProperties(Map<String, Limit> limits) {

	public RateLimitProperties {
		limits = (limits == null) ? Map.of() : Map.copyOf(limits);
	}

	/**
	 * @param capacity how many actions a user may take in one period; also the largest burst
	 * @param period the time in which the whole capacity refills
	 */
	public record Limit(Integer capacity, Duration period) {

	}

	/** The limit in force for each declared category: the override where there is one, the default otherwise. */
	Map<RateLimitCategory, Limit> effective(Collection<RateLimitCategory> declared) {
		Map<String, RateLimitCategory> byName = new LinkedHashMap<>();
		for (RateLimitCategory category : declared) {
			RateLimitCategory other = byName.putIfAbsent(category.name(), category);
			if (other != null && !other.equals(category)) {
				throw new IllegalStateException("The rate limit " + category.name() + " is declared twice");
			}
		}
		for (String name : this.limits.keySet()) {
			if (!byName.containsKey(name)) {
				throw new IllegalStateException("kibootia.rate-limit.limits." + name + " names no rate limit; there are "
						+ byName.keySet());
			}
		}
		Map<RateLimitCategory, Limit> result = new LinkedHashMap<>();
		for (RateLimitCategory category : byName.values()) {
			Limit override = this.limits.get(category.name());
			int capacity = (override != null && override.capacity() != null) ? override.capacity()
					: category.defaultCapacity();
			Duration period = (override != null && override.period() != null) ? override.period()
					: category.defaultPeriod();
			if (capacity < 1 || period.isZero() || period.isNegative()) {
				throw new IllegalStateException("kibootia.rate-limit.limits." + category.name()
						+ " needs a capacity of at least 1 and a positive period");
			}
			result.put(category, new Limit(capacity, period));
		}
		return result;
	}

}
