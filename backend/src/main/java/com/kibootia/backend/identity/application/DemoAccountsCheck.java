package com.kibootia.backend.identity.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.authorization.NoAuthorization;
import com.kibootia.backend.platform.config.ProductionDefaultsException;

/**
 * In production, refuses to run against a realm that has the demo accounts of the local overlay (ADR 0032): their
 * passwords are known to whoever set up a developer's machine, and one of them is meant to become an administrator.
 *
 * <p>If Keycloak cannot be asked, the application starts and says so loudly: refusing would turn a Keycloak outage into
 * an application that cannot be restarted, and the check is of the realm, not of a request.
 */
@Component
@ConditionalOnProperty(name = "kibootia.environment", havingValue = "production")
class DemoAccountsCheck implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(DemoAccountsCheck.class);

	private static final List<String> DEMO_ACCOUNTS = List.of("demo@kibootia.localhost",
			"demo-admin@kibootia.localhost");

	private final IdentityProviderAdmin identityProvider;

	DemoAccountsCheck(IdentityProviderAdmin identityProvider) {
		this.identityProvider = identityProvider;
	}

	@Override
	@NoAuthorization("startup work before any user is signed in; it only reads whether two known accounts exist")
	public void run(ApplicationArguments args) {
		List<String> present;
		try {
			present = DEMO_ACCOUNTS.stream().filter(this.identityProvider::hasAccount).toList();
		}
		catch (IdentityProviderAdmin.Unavailable ex) {
			log.error("Could not ask Keycloak whether the realm has demo accounts; check by hand", ex);
			return;
		}
		if (!present.isEmpty()) {
			throw new ProductionDefaultsException(present.stream()
				.map((email) -> "the Keycloak realm has the demo account " + email
						+ ": apply the production overlay to a new realm, or delete the account")
				.toList());
		}
	}

}
