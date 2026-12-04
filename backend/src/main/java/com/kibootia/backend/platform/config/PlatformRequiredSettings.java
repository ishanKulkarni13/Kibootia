package com.kibootia.backend.platform.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.core.env.Environment;

/** What the platform refuses to run with in production: the local database and token issuer, and demo passwords. */
class PlatformRequiredSettings implements RequiredSettings {

	@Override
	public Map<String, String> required(Environment environment) {
		return Map.of();
	}

	@Override
	public List<String> unfitForProduction(Environment environment) {
		List<String> findings = new ArrayList<>();
		ProductionChecks.publicHttps(findings, environment, "kibootia.security.issuer");
		ProductionChecks.notThisMachine(findings, environment, "kibootia.security.jwk-set-uri");
		if (environment.getProperty("spring.datasource.url", "").contains("//localhost:3307/")) {
			findings.add("spring.datasource.url is the local Compose database");
		}
		ProductionChecks.generatedSecret(findings, environment, "spring.datasource.password");
		for (String demo : List.of("DEMO_USER_PASSWORD", "DEMO_ADMIN_PASSWORD")) {
			if (!environment.getProperty(demo, "").isEmpty()) {
				findings.add(demo + " is set: it belongs to the local demo accounts, which production must not have");
			}
		}
		return findings;
	}

}
