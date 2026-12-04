package com.kibootia.backend.platform.authorization;

import java.util.Objects;
import java.util.Set;

/**
 * A kind of place where a role can apply (ADR 0073): a department, a project, a folder. A module declares its scope
 * types in code; the nodes themselves are data that administrators create and arrange. Kibootia ships none.
 *
 * @param name {@code <module>.<kind>}, for example {@code courses.department}
 * @param parents the types a node of this type may be placed under; empty means only directly under the organization.
 *        {@link #ROOT} stands for the organization. A type may name itself, for nesting to any depth.
 * @param inherits whether a role given at a node of this type also reaches the nodes below it. Off unless declared, so
 *        adding a hierarchy never gives anyone anything by itself (AUTH-007)
 */
public record ScopeType(String name, String description, Set<String> parents, boolean inherits) {

	/** In {@link #parents()}: a node of this type may be placed directly under the organization. */
	public static final String ROOT = "root";

	public ScopeType {
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(description, "description");
		parents = (parents == null || parents.isEmpty()) ? Set.of(ROOT) : Set.copyOf(parents);
	}

	/** A type placed directly under the organization, whose roles do not reach further down. */
	public static ScopeType of(String name, String description) {
		return new ScopeType(name, description, Set.of(), false);
	}

	/** The same type, placeable under the given types (and no others). */
	public ScopeType under(String... types) {
		return new ScopeType(this.name, this.description, Set.of(types), this.inherits);
	}

	/** The same type, whose roles also reach the nodes below the one they are given at. */
	public ScopeType inheriting() {
		return new ScopeType(this.name, this.description, this.parents, true);
	}

}
