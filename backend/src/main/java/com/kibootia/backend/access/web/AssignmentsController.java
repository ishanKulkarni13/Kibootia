package com.kibootia.backend.access.web;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.kibootia.backend.access.application.AccessExplanations;
import com.kibootia.backend.access.application.AssignmentService;

/** Single assignments, at the organization or at a place in it, with a period (ADR 0073). */
@RestController
class AssignmentsController {

	private final AssignmentService assignments;

	private final AccessExplanations explanations;

	private final Clock clock;

	AssignmentsController(AssignmentService assignments, AccessExplanations explanations, Clock clock) {
		this.assignments = assignments;
		this.explanations = explanations;
		this.clock = clock;
	}

	@GetMapping("/api/v1/users/{userId}/assignments")
	List<AssignmentResponse> ofUser(@PathVariable UUID userId) {
		return this.assignments.ofUser(userId)
			.stream()
			.map((assignment) -> AssignmentResponse.of(assignment, this.clock.instant()))
			.toList();
	}

	/** Which roles give the user an action at a place, or take it away, and which of them count there now. */
	@GetMapping("/api/v1/users/{userId}/access")
	ExplanationResponse explain(@PathVariable UUID userId, @RequestParam String action,
			@RequestParam(required = false) UUID scopeId) {
		return ExplanationResponse.of(this.explanations.explain(userId, action, scopeId));
	}

	@PostMapping("/api/v1/users/{userId}/assignments")
	@ApiResponse(responseCode = "201", description = "The role was given.")
	ResponseEntity<AssignmentResponse> create(@PathVariable UUID userId,
			@Valid @RequestBody CreateAssignmentRequest request) {
		AssignmentResponse created = AssignmentResponse.of(this.assignments.create(userId, request.roleId(),
				request.scopeId(), request.validFrom(), request.validUntil()), this.clock.instant());
		return ResponseEntity.created(URI.create("/api/v1/assignments/" + created.id())).body(created);
	}

	@PutMapping("/api/v1/assignments/{id}")
	AssignmentResponse change(@PathVariable UUID id, @Valid @RequestBody ChangeAssignmentRequest request) {
		return AssignmentResponse.of(this.assignments.change(id, request.validFrom(), request.validUntil(),
				request.suspended()), this.clock.instant());
	}

	@DeleteMapping("/api/v1/assignments/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void remove(@PathVariable UUID id) {
		this.assignments.remove(id);
	}

	record CreateAssignmentRequest(@NotNull UUID roleId, UUID scopeId, Instant validFrom, Instant validUntil) {
	}

	record ChangeAssignmentRequest(Instant validFrom, Instant validUntil, @NotNull Boolean suspended) {
	}

}
