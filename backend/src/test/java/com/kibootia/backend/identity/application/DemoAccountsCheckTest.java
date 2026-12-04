package com.kibootia.backend.identity.application;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.kibootia.backend.FakeIdentityProvider;
import com.kibootia.backend.platform.config.ProductionDefaultsException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoAccountsCheckTest {

	private final FakeIdentityProvider keycloak = new FakeIdentityProvider();

	private final DemoAccountsCheck check = new DemoAccountsCheck(this.keycloak);

	@Test
	@DisplayName("a realm without the demo accounts is accepted")
	void cleanRealm() {
		this.keycloak.createUser("someone@example.org", true, List.of());

		assertThatCode(() -> this.check.run(null)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a realm with a demo account stops the application and names it")
	void demoAccount() {
		this.keycloak.createUser("demo-admin@kibootia.localhost", true, List.of());

		assertThatThrownBy(() -> this.check.run(null)).isInstanceOf(ProductionDefaultsException.class)
			.hasMessageContaining("demo-admin@kibootia.localhost");
	}

	@Test
	@DisplayName("a Keycloak that cannot be asked does not stop the application")
	void keycloakDown() {
		this.keycloak.failEverything();

		assertThatCode(() -> this.check.run(null)).doesNotThrowAnyException();
	}

}
