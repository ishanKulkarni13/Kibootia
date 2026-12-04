package com.kibootia.backend.identity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.core.env.Environment;

import com.kibootia.backend.platform.config.ProductionChecks;
import com.kibootia.backend.platform.config.RequiredSettings;

/** What the identity module cannot start without: the secret of its Keycloak service account. */
class IdentityRequiredSettings implements RequiredSettings {

	@Override
	public Map<String, String> required(Environment environment) {
		return Map.of("kibootia.identity.keycloak.client-secret",
				"Set KEYCLOAK_ADMIN_CLIENT_SECRET, the secret of the kibootia-admin service-account client (run "
						+ "'pnpm bootstrap' to create .env from .env.example, or export the variable).");
	}

	@Override
	public List<String> unfitForProduction(Environment environment) {
		List<String> findings = new ArrayList<>();
		ProductionChecks.publicHttps(findings, environment, "kibootia.identity.public-base-url");
		ProductionChecks.notThisMachine(findings, environment, "kibootia.identity.keycloak.base-url");
		ProductionChecks.generatedSecret(findings, environment, "kibootia.identity.keycloak.client-secret");
		return findings;
	}

}
