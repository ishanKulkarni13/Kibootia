package com.kibootia.backend.platform.config;

import java.util.List;

/** The application was told it runs in production and found settings that only fit development (ADR 0032). */
public class ProductionDefaultsException extends RuntimeException {

	private final transient List<String> findings;

	public ProductionDefaultsException(List<String> findings) {
		super("Not fit for production: " + String.join("; ", findings));
		this.findings = List.copyOf(findings);
	}

	public List<String> getFindings() {
		return this.findings;
	}

}
