package com.kibootia.backend.platform.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.util.StringUtils;

/**
 * Fails startup with a message naming the setting when a required value is missing. What is required comes from each
 * module's {@link RequiredSettings}. Secret values are never included in the message.
 */
class RequiredSettingsEnvironmentPostProcessor implements EnvironmentPostProcessor {

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		SpringFactoriesLoader.forDefaultResourceLocation()
			.load(RequiredSettings.class)
			.forEach((settings) -> settings.required(environment)
				.forEach((setting, hint) -> require(environment, setting, hint)));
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
