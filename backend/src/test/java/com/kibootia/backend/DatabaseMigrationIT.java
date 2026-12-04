package com.kibootia.backend;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The migration step of a deployment brings an empty database up to date with only the database settings: no Keycloak,
 * no storage, no web server. The test's own placeholder settings are left out.
 */
@Testcontainers
class DatabaseMigrationIT {

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withCommand("--performance-schema=OFF",
			"--innodb-buffer-pool-size=64M");

	@Test
	@DisplayName("applies every migration, even where the application has them switched off")
	void migrates() {
		try (ConfigurableApplicationContext context = DatabaseMigration.run("migrate",
				"--spring.config.location=classpath:/application.properties",
				"--spring.datasource.url=" + MYSQL.getJdbcUrl(), "--spring.datasource.username=" + MYSQL.getUsername(),
				"--spring.datasource.password=" + MYSQL.getPassword(), "--spring.flyway.enabled=false")) {
			JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));

			assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success = 0", Integer.class))
				.isZero();
			assertThat(jdbc.queryForList(
					"select table_name from information_schema.tables where table_schema = database()", String.class))
				.contains("user_profile", "role_assignment", "audit_entry", "event_publication");
		}
	}

}
