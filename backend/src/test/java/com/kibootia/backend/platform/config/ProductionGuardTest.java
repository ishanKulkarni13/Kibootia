package com.kibootia.backend.platform.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Production refuses development defaults (ADR 0032); development is not asked. */
class ProductionGuardTest {

	/** Long enough and not the placeholder, which is all a generated secret is checked for. */
	private static final String SECRET = "s".repeat(32);

	private final RequiredSettingsEnvironmentPostProcessor processor = new RequiredSettingsEnvironmentPostProcessor();

	private static MockEnvironment production() {
		return new MockEnvironment().withProperty("kibootia.environment", "production")
			.withProperty("spring.datasource.url", "jdbc:mysql://mysql:3306/kibootia")
			.withProperty("spring.datasource.password", SECRET)
			.withProperty("kibootia.security.issuer", "https://auth.kibootia.test/realms/kibootia")
			.withProperty("kibootia.security.jwk-set-uri",
					"http://keycloak:8080/realms/kibootia/protocol/openid-connect/certs")
			.withProperty("kibootia.identity.public-base-url", "https://kibootia.test")
			.withProperty("kibootia.identity.keycloak.base-url", "http://keycloak:8080")
			.withProperty("kibootia.identity.keycloak.client-secret", SECRET)
			.withProperty("kibootia.files.endpoint", "https://storage.kibootia.test")
			.withProperty("kibootia.files.access-key", "AKIAEXAMPLE")
			.withProperty("kibootia.files.secret-key", SECRET);
	}

	@Test
	@DisplayName("a deployment with its own addresses and generated secrets starts")
	void productionStarts() {
		assertThatCode(() -> this.processor.postProcessEnvironment(production(), null)).doesNotThrowAnyException();
	}

	@ParameterizedTest(name = "{0}={1}")
	@CsvSource({ "kibootia.security.issuer, http://auth.kibootia.test/realms/kibootia",
			"kibootia.security.issuer, https://localhost:8180/realms/kibootia",
			"kibootia.security.jwk-set-uri, http://localhost:8180/certs",
			"kibootia.identity.public-base-url, http://localhost:3470",
			"kibootia.identity.keycloak.base-url, http://127.0.0.1:8180",
			"kibootia.identity.keycloak.client-secret, CHANGE_ME_CHANGE_ME_CHANGE_ME",
			"spring.datasource.url, jdbc:mysql://localhost:3307/kibootia", "spring.datasource.password, short",
			"kibootia.files.endpoint, http://localhost:9000", "kibootia.files.access-key, CHANGE_ME",
			"kibootia.files.secret-key, minioadmin", "DEMO_USER_PASSWORD, anything",
			"DEMO_ADMIN_PASSWORD, anything" })
	@DisplayName("each development default is refused, and named")
	void developmentDefaultsAreRefused(String setting, String value) {
		MockEnvironment environment = production().withProperty(setting, value);

		assertThatThrownBy(() -> this.processor.postProcessEnvironment(environment, null))
			.isInstanceOfSatisfying(ProductionDefaultsException.class,
					(refused) -> assertThat(refused.getFindings()).singleElement().asString().contains(setting));
	}

	@Test
	@DisplayName("storage settings are not asked about while files are switched off")
	void filesOff() {
		MockEnvironment environment = production().withProperty("kibootia.files.enabled", "false")
			.withProperty("kibootia.files.endpoint", "http://localhost:9000");

		assertThatCode(() -> this.processor.postProcessEnvironment(environment, null)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("no message carries a secret")
	void noSecretInTheMessage() {
		MockEnvironment environment = production().withProperty("spring.datasource.password", "hunter2");

		assertThatThrownBy(() -> this.processor.postProcessEnvironment(environment, null))
			.hasMessageNotContaining("hunter2");
	}

	@Test
	@DisplayName("a misspelt environment is refused instead of meaning development")
	void unknownEnvironment() {
		assertThatThrownBy(() -> this.processor.postProcessEnvironment(production().withProperty("kibootia.environment", "prod"), null))
			.isInstanceOf(ProductionDefaultsException.class)
			.hasMessageContaining("development or production");
	}

	@Test
	@DisplayName("development accepts the local defaults")
	void developmentIsNotAsked() {
		MockEnvironment environment = production().withProperty("kibootia.environment", "development")
			.withProperty("kibootia.security.issuer", "http://localhost:8180/realms/kibootia");

		assertThatCode(() -> this.processor.postProcessEnvironment(environment, null)).doesNotThrowAnyException();
	}

}
