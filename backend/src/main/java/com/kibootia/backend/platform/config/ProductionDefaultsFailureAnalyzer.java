package com.kibootia.backend.platform.config;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Turns {@link ProductionDefaultsException} into a list to work through instead of a stack trace. */
class ProductionDefaultsFailureAnalyzer extends AbstractFailureAnalyzer<ProductionDefaultsException> {

	@Override
	protected FailureAnalysis analyze(Throwable rootFailure, ProductionDefaultsException cause) {
		return new FailureAnalysis(
				"This installation says it is production but is set up like development:\n  - "
						+ String.join("\n  - ", cause.getFindings()),
				"Correct each setting (see the application configuration document). Do not remove kibootia.environment=production to "
						+ "get past this on a real deployment.",
				cause);
	}

}
