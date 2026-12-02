package com.kibootia.backend.platform.config;

import java.util.Map;

import org.springframework.core.env.Environment;

/**
 * The settings a module cannot start without (ADR 0057). Listed in {@code META-INF/spring.factories}, because they are
 * checked before any bean exists.
 */
public interface RequiredSettings {

	/**
	 * Each required setting, mapped to the hint shown to the developer when it is missing, in the order to check them.
	 * Empty while the module is switched off. Hints never contain a value.
	 */
	Map<String, String> required(Environment environment);

}
