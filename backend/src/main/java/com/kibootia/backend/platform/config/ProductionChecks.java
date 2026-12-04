package com.kibootia.backend.platform.config;

import java.net.URI;
import java.util.List;
import java.util.Locale;

import org.springframework.core.env.Environment;

/**
 * The questions a module asks about its settings before it lets the application start in production (ADR 0032). Each
 * adds a sentence naming the setting to the findings when the answer is no. No sentence ever contains a secret.
 */
public final class ProductionChecks {

	/** Anything shorter is not a generated secret; 'pnpm bootstrap' makes 32 characters. */
	private static final int SHORTEST_SECRET = 16;

	private ProductionChecks() {
	}

	/** The address browsers and tokens use: HTTPS, on a name that is not this machine. */
	public static void publicHttps(List<String> findings, Environment environment, String setting) {
		URI address = address(findings, environment, setting);
		if (address != null && (!"https".equalsIgnoreCase(address.getScheme()) || isThisMachine(address.getHost()))) {
			findings.add(setting + " must be an https address of this deployment, not " + address.getScheme() + "://"
					+ address.getHost());
		}
	}

	/** An address the server calls: it may be on a private network, but not the developer's own machine. */
	public static void notThisMachine(List<String> findings, Environment environment, String setting) {
		URI address = address(findings, environment, setting);
		if (address != null && isThisMachine(address.getHost())) {
			findings.add(setting + " points at this machine (" + address.getHost() + "), the development default");
		}
	}

	/** A secret that was generated: not the placeholder of {@code .env.example}, and not short enough to be typed. */
	public static void generatedSecret(List<String> findings, Environment environment, String setting) {
		String value = environment.getProperty(setting, "");
		if (isPlaceholder(value) || value.length() < SHORTEST_SECRET) {
			findings.add(setting + " must be a generated secret of at least " + SHORTEST_SECRET + " characters");
		}
	}

	/** Whether the value is the placeholder of {@code .env.example}. */
	public static boolean isPlaceholder(String value) {
		return value.toUpperCase(Locale.ROOT).contains("CHANGE_ME");
	}

	static boolean isThisMachine(String host) {
		String name = host.toLowerCase(Locale.ROOT);
		return name.equals("localhost") || name.endsWith(".localhost") || name.startsWith("127.") || name.equals("0.0.0.0")
				|| name.equals("[::1]");
	}

	private static URI address(List<String> findings, Environment environment, String setting) {
		String value = environment.getProperty(setting, "").strip();
		try {
			URI address = URI.create(value);
			if (address.getHost() != null) {
				return address;
			}
		}
		catch (IllegalArgumentException notAnAddress) {
			// Reported below, like any other value that is not an address.
		}
		findings.add(setting + " must be a full address, such as https://app.example.org");
		return null;
	}

}
