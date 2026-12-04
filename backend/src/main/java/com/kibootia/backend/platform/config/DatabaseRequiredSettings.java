package com.kibootia.backend.platform.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.core.env.Environment;

/** The application cannot start without its database. */
class DatabaseRequiredSettings implements RequiredSettings {

	@Override
	public Map<String, String> required(Environment environment) {
		return Map.of("spring.datasource.password",
				"Set MYSQL_PASSWORD (run 'pnpm bootstrap' to create .env from .env.example, or export the variable).");
	}

	@Override
	public List<String> unfitForProduction(Environment environment) {
		List<String> findings = new ArrayList<>();
		if (environment.getProperty("spring.datasource.url", "").contains("//localhost:3307/")) {
			findings.add("spring.datasource.url is the local Compose database");
		}
		ProductionChecks.generatedSecret(findings, environment, "spring.datasource.password");
		return findings;
	}

}
