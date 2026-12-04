package com.kibootia.backend;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The one-shot migration step of a deployment ({@code java ... JarLauncher migrate}): applies the Flyway migrations and
 * nothing else, so it needs the database settings only and runs before any instance of the application starts. A failed
 * migration ends the process with a non-zero status, which stops the deployment.
 */
@ImportAutoConfiguration({ DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class })
final class DatabaseMigration {

	/** The argument that asks for this instead of the application. */
	static final String COMMAND = "migrate";

	static ConfigurableApplicationContext run(String... args) {
		List<String> arguments = new ArrayList<>(List.of(args));
		arguments.remove(COMMAND);
		// Whatever the application's own setting says: migrating is the whole point of this run. An argument that says
		// otherwise is removed, because two values for one argument are joined and would switch Flyway off.
		arguments.removeIf((argument) -> argument.startsWith("--spring.flyway.enabled"));
		arguments.add("--spring.flyway.enabled=true");
		return new SpringApplicationBuilder(DatabaseMigration.class).web(WebApplicationType.NONE)
			.properties("kibootia.migrate-only=true")
			.run(arguments.toArray(String[]::new));
	}

	static void runAndExit(String... args) {
		System.exit(SpringApplication.exit(run(args)));
	}

}
