package com.kibootia.backend.access.web;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.kibootia.backend.access.application.AssignmentService;
import com.kibootia.backend.access.application.ScopeNode;
import com.kibootia.backend.access.application.ScopeService;
import com.kibootia.backend.platform.authorization.ScopeType;
import com.kibootia.backend.platform.tenancy.TenantContext;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** The places inside the organization where roles can apply (ADR 0073), and who holds a role at each. */
@RestController
@RequestMapping("/api/v1/scopes")
class ScopesController {

	private final ScopeService scopes;

	private final AssignmentService assignments;

	private final Clock clock;

	ScopesController(ScopeService scopes, AssignmentService assignments, Clock clock) {
		this.scopes = scopes;
		this.assignments = assignments;
		this.clock = clock;
	}

	/** Whether places are used here, and which kinds the application declares. */
	@GetMapping("/types")
	ScopeCatalogueResponse types() {
		return new ScopeCatalogueResponse(this.scopes.enabled(), TenantContext.require(),
				this.scopes.types().stream().map(ScopeTypeResponse::of).toList());
	}

	/** The places directly under {@code parentId}, or under the organization. */
	@GetMapping
	List<ScopeResponse> children(@RequestParam(required = false) UUID parentId) {
		return this.scopes.childrenOf(parentId).stream().map(ScopeResponse::of).toList();
	}

	@GetMapping("/{id}")
	ScopeResponse get(@PathVariable UUID id) {
		return ScopeResponse.of(this.scopes.get(id));
	}

	@GetMapping("/{id}/assignments")
	List<AssignmentResponse> assignments(@PathVariable UUID id) {
		return this.assignments.atNode(id)
			.stream()
			.map((assignment) -> AssignmentResponse.of(assignment, this.clock.instant()))
			.toList();
	}

	@PostMapping
	@ApiResponse(responseCode = "201", description = "The place was created; `Location` is its URL.")
	ResponseEntity<ScopeResponse> create(@Valid @RequestBody CreateScopeRequest request) {
		ScopeResponse created = ScopeResponse.of(this.scopes.create(request.parentId(), request.type(), request.name(),
				request.inheritsFromAbove() == null || request.inheritsFromAbove()));
		return ResponseEntity.created(URI.create("/api/v1/scopes/" + created.id())).body(created);
	}

	@PutMapping("/{id}")
	ScopeResponse change(@PathVariable UUID id, @Valid @RequestBody UpdateScopeRequest request) {
		return ScopeResponse.of(this.scopes.change(id, request.version(), request.name(), request.parentId(),
				request.inheritsFromAbove()));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		this.scopes.delete(id);
	}

	record CreateScopeRequest(UUID parentId, @NotBlank String type, @NotBlank @Size(max = 120) String name,
			Boolean inheritsFromAbove) {
	}

	record UpdateScopeRequest(@NotNull Long version, @NotBlank @Size(max = 120) String name, UUID parentId,
			@NotNull Boolean inheritsFromAbove) {
	}

	record ScopeResponse(@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) UUID id,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) String type, UUID parentId,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) String name,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) boolean inheritsFromAbove,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) long version) {

		static ScopeResponse of(ScopeNode node) {
			return new ScopeResponse(node.id(), node.type(), node.parentId(), node.name(), node.inheritsFromAbove(),
					node.version());
		}

	}

	record ScopeTypeResponse(@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) String name,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) String description,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) List<String> parents,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) boolean inherits) {

		static ScopeTypeResponse of(ScopeType type) {
			return new ScopeTypeResponse(type.name(), type.description(), type.parents().stream().sorted().toList(),
					type.inherits());
		}

	}

	/** {@code rootId} is the place that means the whole organization, as assignments name it. */
	record ScopeCatalogueResponse(@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) boolean enabled,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) UUID rootId,
			@io.swagger.v3.oas.annotations.media.Schema(requiredMode = REQUIRED) List<ScopeTypeResponse> types) {
	}

}
