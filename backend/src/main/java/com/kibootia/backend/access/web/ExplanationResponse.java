package com.kibootia.backend.access.web;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.kibootia.backend.access.application.AccessExplanations;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/**
 * Why a user has, or does not have, an action at a place (ADR 0073).
 *
 * @param scopeId the place asked about; the tenant's ID means the whole organization
 * @param sources every grant of the user's roles that says something about the action
 */
record ExplanationResponse(@Schema(requiredMode = REQUIRED) String action, @Schema(requiredMode = REQUIRED) UUID scopeId,
		@Schema(requiredMode = REQUIRED) List<SourceResponse> sources) {

	record SourceResponse(@Schema(requiredMode = REQUIRED) UUID assignmentId,
			@Schema(requiredMode = REQUIRED) UUID roleId, @Schema(requiredMode = REQUIRED) String roleName,
			@Schema(requiredMode = REQUIRED) UUID scopeId, @Schema(requiredMode = REQUIRED) String effect,
			@Schema(requiredMode = REQUIRED) String reach,
			@Schema(requiredMode = REQUIRED) AccessExplanations.Status status) {
	}

	static ExplanationResponse of(AccessExplanations.Explanation explanation) {
		return new ExplanationResponse(explanation.action(), explanation.scopeId(),
				explanation.sources()
					.stream()
					.map((source) -> new SourceResponse(source.assignmentId(), source.roleId(), source.roleName(),
							source.scopeId(), source.grant().effect().name(), source.grant().reach().code(),
							source.status()))
					.toList());
	}

}
