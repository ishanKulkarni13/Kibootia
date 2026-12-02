package com.kibootia.backend.files;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.env.Environment;

import com.kibootia.backend.platform.config.RequiredSettings;

/**
 * What the files module cannot start without, while it is on (ADR 0024): with {@code kibootia.files.enabled=false} the
 * application starts without any storage setting.
 */
class FilesRequiredSettings implements RequiredSettings {

	@Override
	public Map<String, String> required(Environment environment) {
		if ("false".equalsIgnoreCase(environment.getProperty("kibootia.files.enabled", "true").strip())) {
			return Map.of();
		}
		Map<String, String> required = new LinkedHashMap<>();
		required.put("kibootia.files.access-key",
				"Set KIBOOTIA_FILES_ACCESS_KEY, the access key of the object store (run 'pnpm bootstrap' to create .env "
						+ "from .env.example, export the variable, or set kibootia.files.enabled=false to run without files).");
		required.put("kibootia.files.secret-key",
				"Set KIBOOTIA_FILES_SECRET_KEY, the secret key of the object store (run 'pnpm bootstrap' to create .env "
						+ "from .env.example, export the variable, or set kibootia.files.enabled=false to run without files).");
		return required;
	}

}
