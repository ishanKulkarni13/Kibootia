package com.kibootia.backend.platform.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Secrets mounted as files are read as settings (ADR 0032), as Docker mounts them in {@code /run/secrets}. The whole
 * configuration is loaded, so the startup check for required settings must be satisfied by the files too.
 */
class SecretFilesTest {

	@Configuration(proxyBeanMethods = false)
	static class Nothing {

	}

	@Test
	@DisplayName("a file named after a setting supplies it, without its line break")
	void filesSupplySecrets(@TempDir Path secrets) throws IOException {
		Files.writeString(secrets.resolve("MYSQL_PASSWORD"), "database-from-a-file\n");
		Files.writeString(secrets.resolve("KEYCLOAK_ADMIN_CLIENT_SECRET"), "keycloak-from-a-file\n");
		Files.writeString(secrets.resolve("KIBOOTIA_FILES_ACCESS_KEY"), "access-from-a-file\n");
		Files.writeString(secrets.resolve("KIBOOTIA_FILES_SECRET_KEY"), "secret-from-a-file\n");
		SpringApplication application = new SpringApplication(Nothing.class);
		application.setWebApplicationType(WebApplicationType.NONE);

		try (ConfigurableApplicationContext context = application
			// Only the shipped configuration: the one the tests add supplies placeholders that would outrank the files.
			.run("--spring.config.location=classpath:/application.properties",
					"--KIBOOTIA_SECRETS_DIR=" + secrets.toString().replace(java.io.File.separatorChar, '/'))) {
			assertThat(context.getEnvironment().getProperty("spring.datasource.password"))
				.isEqualTo("database-from-a-file");
			assertThat(context.getEnvironment().getProperty("kibootia.identity.keycloak.client-secret"))
				.isEqualTo("keycloak-from-a-file");
			assertThat(context.getEnvironment().getProperty("kibootia.files.secret-key")).isEqualTo("secret-from-a-file");
		}
	}

}
