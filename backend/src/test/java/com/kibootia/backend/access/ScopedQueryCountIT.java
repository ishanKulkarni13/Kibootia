package com.kibootia.backend.access;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.TestPropertySource;

import com.kibootia.backend.AdminApiTest;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.Resource;
import com.kibootia.backend.platform.authorization.ResourceRef;
import com.kibootia.backend.platform.tenancy.TenantContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What a decision costs once places are involved (acceptance criterion 5 of milestone 9): one statement more than
 * without them, however deep the record lies. {@link DecisionQueryCountIT} holds the cost without places.
 */
@Import({ ScopeFixtures.class, DecisionQueryCountIT.Counting.class })
@TestPropertySource(properties = "kibootia.access.scopes-enabled=true")
class ScopedQueryCountIT extends AdminApiTest {

	@Autowired
	Authorization authorization;

	@AfterEach
	void stop() {
		SecurityContextHolder.clearContext();
	}

	record Binder(UUID id, UUID place) implements Resource {

		@Override
		public ResourceRef resourceRef() {
			return ResourceRef.of(ScopeFixtures.BINDER, this.id, TenantContext.DEFAULT_TENANT)
				.inScopes(List.of(this.place));
		}

	}

	private <T> int statementsFor(Callable<T> decision) {
		Jwt token = Jwt.withTokenValue("t").header("alg", "none").subject(ALICE.toString()).claim("email_verified", true)
			.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(token));
		return TenantContext.callAs(TenantContext.DEFAULT_TENANT, () -> {
			DecisionQueryCountIT.start();
			decision.call();
			return DecisionQueryCountIT.counted();
		});
	}

	@Test
	@DisplayName("a decision on a record in a place is two statements and a list's filter one, at any depth")
	void costDoesNotGrowWithDepth() throws Exception {
		ensureAdmin();
		signIn(ALICE);
		UUID top = node(null, ScopeFixtures.FACULTY, "Faculty");
		UUID shallow = node(top, ScopeFixtures.DEPARTMENT, "Level 2");
		UUID deep = shallow;
		for (int level = 3; level <= 9; level++) {
			deep = node(deep, ScopeFixtures.DEPARTMENT, "Level " + level);
		}
		post(admin(), "/api/v1/users/" + ALICE + "/assignments",
				"{\"roleId\":\"" + createRole("Reader", ScopeFixtures.VIEW) + "\",\"scopeId\":\"" + top + "\"}")
			.andExpect(status().isCreated());

		Binder near = new Binder(UUID.randomUUID(), shallow);
		Binder far = new Binder(UUID.randomUUID(), deep);
		assertThat(statementsFor(() -> {
			assertThat(this.authorization.decide(ScopeFixtures.VIEW, far).allowed()).isTrue();
			return null;
		})).isEqualTo(2);
		assertThat(statementsFor(() -> this.authorization.decide(ScopeFixtures.VIEW, near))).isEqualTo(2);
		// A refusal for a record in a place costs the same.
		assertThat(statementsFor(() -> this.authorization.decide(ScopeFixtures.VIEW,
				new Binder(UUID.randomUUID(), TenantContext.DEFAULT_TENANT))))
			.isEqualTo(2);
		assertThat(statementsFor(() -> this.authorization.filter(ScopeFixtures.VIEW))).isEqualTo(1);
	}

	private UUID node(UUID parent, String type, String name) throws Exception {
		String body = "{" + (parent == null ? "" : "\"parentId\":\"" + parent + "\",") + "\"type\":\"" + type
				+ "\",\"name\":\"" + name + "\",\"inheritsFromAbove\":true}";
		return UUID.fromString(read(post(admin(), "/api/v1/scopes", body).andExpect(status().isCreated()), "$.id"));
	}

}
