package com.kibootia.backend.platform.authorization;

import java.util.Objects;
import java.util.Set;

/**
 * A kind of record a module protects (ADR 0054), declared in code with the relations a principal can have to one record.
 * A relation it declares is a reach a grant of its actions can have: a type with {@code owner} can be granted for "my
 * own records". Undeclared types and relations stop the application at startup.
 *
 * @param name {@code <module>.<resource>}, for example {@code notes.note}
 * @param relations the relations a record of this type can carry, for example {@code owner}
 * @param scoped whether a record of this type can lie in scope nodes (ADR 0073), so that a role given at a node reaches
 *        it; its module stores which nodes
 */
public record ResourceType(String name, String description, Set<String> relations, boolean scoped) {

	public ResourceType {
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(description, "description");
		relations = Set.copyOf(relations);
	}

	public static ResourceType of(String name, String description, String... relations) {
		return new ResourceType(name, description, Set.of(relations), false);
	}

	/** The same type, whose records can lie in scope nodes. */
	public ResourceType inScopes() {
		return new ResourceType(this.name, this.description, this.relations, true);
	}

}
