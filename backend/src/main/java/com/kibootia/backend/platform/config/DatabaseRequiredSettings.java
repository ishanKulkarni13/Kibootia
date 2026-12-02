package com.kibootia.backend.platform.config;

import java.util.Map;

import org.springframework.core.env.Environment;

/** The application cannot start without its database. */
class DatabaseRequiredSettings implements RequiredSettings {

	@Override
	public Map<String, String> required(Environment environment) {
		return Map.of("spring.datasource.password",
				"Set MYSQL_PASSWORD (run 'pnpm bootstrap' to create .env from .env.example, or export the variable).");
	}

}
