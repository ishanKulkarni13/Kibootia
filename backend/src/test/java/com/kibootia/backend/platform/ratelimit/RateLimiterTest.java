package com.kibootia.backend.platform.ratelimit;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.ratelimit.RateLimitProperties.Limit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimiterTest {

	static final UUID ALICE = UUID.fromString("11111111-1111-7111-8111-111111111111");

	static final UUID BOB = UUID.fromString("22222222-2222-7222-8222-222222222222");

	/** No registry: the limiter must work without metrics. */
	static final ObjectProvider<MeterRegistry> METERS = new StaticListableBeanFactory().getBeanProvider(MeterRegistry.class);

	static final RateLimitCategory INVITATIONS = new RateLimitCategory("invitations", 20, Duration.ofHours(1));

	static final RateLimitCategory ADMIN_ACTIONS = new RateLimitCategory("admin-actions", 120, Duration.ofMinutes(1));

	static final RateLimitCategory VERIFICATION_RESEND = new RateLimitCategory("verification-resend", 3,
			Duration.ofHours(1));

	static final RateLimitProvider DECLARED = () -> List.of(INVITATIONS, ADMIN_ACTIONS, VERIFICATION_RESEND,
			new RateLimitCategory("uploads", 30, Duration.ofMinutes(10)));

	static RateLimiter limiter(Map<String, Limit> limits) {
		// The overload that names the user does not need the current caller.
		return new RateLimiter(null, new RateLimitProperties(limits), List.of(DECLARED), METERS);
	}

	@Test
	@DisplayName("allows the capacity, then answers 429 with a Retry-After of at least a second")
	void refusesWhenTheBucketIsEmpty() {
		RateLimiter limiter = limiter(Map.of("invitations", new Limit(2, Duration.ofHours(1))));

		limiter.acquire(INVITATIONS, ALICE);
		limiter.acquire(INVITATIONS, ALICE);

		assertThatThrownBy(() -> limiter.acquire(INVITATIONS, ALICE))
			.isInstanceOfSatisfying(ApiException.class, (ex) -> {
				assertThat(ex.status().value()).isEqualTo(429);
				assertThat(ex.code()).isEqualTo("platform.rate_limited");
				assertThat(Long.parseLong(ex.headers().getFirst("Retry-After"))).isBetween(1L, 3600L);
			});
	}

	@Test
	@DisplayName("keeps a bucket per user, so one user's flood does not block another")
	void bucketsArePerUser() {
		RateLimiter limiter = limiter(Map.of("invitations", new Limit(1, Duration.ofHours(1))));

		limiter.acquire(INVITATIONS, ALICE);

		assertThatThrownBy(() -> limiter.acquire(INVITATIONS, ALICE)).isInstanceOf(ApiException.class);
		assertThatCode(() -> limiter.acquire(INVITATIONS, BOB)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("keeps a bucket per category, so invitations do not use up administrative actions")
	void bucketsArePerCategory() {
		RateLimiter limiter = limiter(Map.of("invitations", new Limit(1, Duration.ofHours(1))));

		limiter.acquire(INVITATIONS, ALICE);

		assertThatCode(() -> limiter.acquire(ADMIN_ACTIONS, ALICE)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a category that is not configured keeps its default")
	void defaultsApply() {
		RateLimiter limiter = limiter(Map.of());

		for (int i = 0; i < VERIFICATION_RESEND.defaultCapacity(); i++) {
			limiter.acquire(VERIFICATION_RESEND, ALICE);
		}

		assertThatThrownBy(() -> limiter.acquire(VERIFICATION_RESEND, ALICE))
			.isInstanceOf(ApiException.class);
	}

	@Test
	@DisplayName("refuses a limit that cannot work")
	void refusesNonsenseLimits() {
		assertThatThrownBy(() -> limiter(Map.of("uploads", new Limit(0, Duration.ofMinutes(1)))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("uploads");
		assertThatThrownBy(() -> limiter(Map.of("uploads", new Limit(5, Duration.ZERO))))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("a limit that names no category, and a category nobody declared, are mistakes found at once (ADR 0057)")
	void unknownNamesAreRefused() {
		assertThatThrownBy(() -> limiter(Map.of("invitation", new Limit(1, Duration.ofHours(1)))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("invitation");
		RateLimiter limiter = limiter(Map.of());
		assertThatThrownBy(() -> limiter.acquire(new RateLimitCategory("undeclared", 1, Duration.ofHours(1)), ALICE))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("counts every refusal by category, and nothing that was allowed (ADR 0061)")
	void refusalsAreCounted() {
		SimpleMeterRegistry meters = new SimpleMeterRegistry();
		StaticListableBeanFactory beans = new StaticListableBeanFactory();
		beans.addBean("meters", meters);
		RateLimiter limiter = new RateLimiter(null,
				new RateLimitProperties(Map.of("invitations", new Limit(1, Duration.ofHours(1)))), List.of(DECLARED),
				beans.getBeanProvider(MeterRegistry.class));

		limiter.acquire(INVITATIONS, ALICE);
		assertThat(meters.find(RateLimiter.REJECTIONS).counter()).as("an allowed request is not counted").isNull();
		assertThatThrownBy(() -> limiter.acquire(INVITATIONS, ALICE)).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> limiter.acquire(INVITATIONS, ALICE)).isInstanceOf(ApiException.class);

		assertThat(meters.get(RateLimiter.REJECTIONS).tag("category", "invitations").counter().count()).isEqualTo(2.0);
	}

}
