package com.kibootia.backend.platform.config;

import java.util.List;
import java.util.Locale;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.util.StringUtils;

/**
 * Fails startup with a message naming the setting when a required value is missing. What is required comes from each
 * module's {@link RequiredSettings}. In production it also fails on settings that only fit development (ADR 0032).
 * Secret values are never included in a message.
 */
class RequiredSettingsEnvironmentPostProcessor implements EnvironmentPostProcessor {

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		// The migration step (the `migrate` command) reads the database settings and nothing else.
		boolean migrateOnly = environment.getProperty("kibootia.migrate-only", Boolean.class, false);
		List<RequiredSettings> checked = SpringFactoriesLoader.forDefaultResourceLocation()
			.load(RequiredSettings.class)
			.stream()
			.filter((settings) -> !migrateOnly || settings instanceof DatabaseRequiredSettings)
			.toList();
		checked.forEach((settings) -> settings.required(environment)
			.forEach((setting, hint) -> require(environment, setting, hint)));
		if (isProduction(environment)) {
			List<String> findings = checked.stream()
				.flatMap((settings) -> settings.unfitForProduction(environment).stream())
				.toList();
			if (!findings.isEmpty()) {
				throw new ProductionDefaultsException(findings);
			}
		}
	}

	/** A value that is neither is refused: "prod" must not quietly mean development. */
	private static boolean isProduction(ConfigurableEnvironment environment) {
		String kind = environment.getProperty("kibootia.environment", "development").strip().toLowerCase(Locale.ROOT);
		if (!kind.equals("development") && !kind.equals("production")) {
			throw new ProductionDefaultsException(
					List.of("kibootia.environment must be development or production, not " + kind));
		}
		return kind.equals("production");
	}

	private static void require(ConfigurableEnvironment environment, String setting, String hint) {
		if (!isPresent(environment, setting)) {
			throw new MissingRequiredSettingException(setting, hint);
		}
	}

	private static boolean isPresent(ConfigurableEnvironment environment, String setting) {
		try {
			return StringUtils.hasText(environment.getProperty(setting));
		}
		catch (IllegalArgumentException unresolvedPlaceholder) {
			return false;
		}
	}

}
