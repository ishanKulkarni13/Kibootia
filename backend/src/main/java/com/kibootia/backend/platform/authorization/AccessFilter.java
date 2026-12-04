package com.kibootia.backend.platform.authorization;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Which records of a type a principal may act on, for a list (ADR 0055, point 4). The module's store turns it into its
 * query condition, so the database filters and paging and totals stay correct (ADR 0044).
 *
 * <p>It replaces the three-value {@code Scope} of contract version 1. A filter is nothing, everything in the tenant, or
 * records matching an {@link Alternative}: a relation the principal has to them, or the scope nodes they lie in; and
 * possibly {@link Except} those in some nodes. Named conditions are added in a later phase. A store that meets a kind it
 * does not know must refuse, never ignore it: {@link #unsupported} says so. Only a resource type declared as lying in
 * scope nodes ever gets a filter that mentions them.
 */
public sealed interface AccessFilter
		permits AccessFilter.Nothing, AccessFilter.Everything, AccessFilter.AnyOf, AccessFilter.Except {

	Nothing NOTHING = new Nothing();

	Everything EVERYTHING = new Everything();

	/** The principal may act on no record: the list is refused, or is empty. */
	record Nothing() implements AccessFilter {
	}

	/** Every record of the principal's tenant. */
	record Everything() implements AccessFilter {
	}

	/** Records that match at least one alternative. */
	record AnyOf(List<Alternative> alternatives) implements AccessFilter {

		public AnyOf {
			if (alternatives == null || alternatives.isEmpty()) {
				throw new IllegalArgumentException("An AnyOf filter needs at least one alternative; use NOTHING instead");
			}
			alternatives = List.copyOf(alternatives);
		}

	}

	/**
	 * The records of {@code allowed}, without any that lies in one of these nodes or below them: where a deny given at a
	 * node applies.
	 */
	record Except(AccessFilter allowed, Set<UUID> deniedSubtrees) implements AccessFilter {

		public Except {
			Objects.requireNonNull(allowed, "allowed");
			if (!(allowed instanceof Everything || allowed instanceof AnyOf)) {
				throw new IllegalArgumentException("Only everything or a list of alternatives can have exceptions");
			}
			if (deniedSubtrees == null || deniedSubtrees.isEmpty()) {
				throw new IllegalArgumentException("An exception needs at least one node");
			}
			deniedSubtrees = Set.copyOf(deniedSubtrees);
		}

	}

	/** One way a record can be reachable. */
	sealed interface Alternative permits RelatedTo, Unscoped, UnderScopes, Within {
	}

	/** Records to which {@code subject} has {@code relation}, for example the records the subject owns. */
	record RelatedTo(String relation, UUID subject) implements Alternative {
	}

	/** Records that lie in no scope node: they belong to the organization as a whole. */
	record Unscoped() implements Alternative {
	}

	/**
	 * Records lying directly in one of the {@code exact} nodes, or in one of the {@code subtrees} nodes or below it
	 * without crossing a node that does not inherit from above.
	 */
	record UnderScopes(Set<UUID> exact, Set<UUID> subtrees) implements Alternative {

		public UnderScopes {
			exact = (exact == null) ? Set.of() : Set.copyOf(exact);
			subtrees = (subtrees == null) ? Set.of() : Set.copyOf(subtrees);
			if (exact.isEmpty() && subtrees.isEmpty()) {
				throw new IllegalArgumentException("A scope alternative needs at least one node");
			}
		}

	}

	/** Records that are under {@code scope} and also related: a relation granted by a role given at a node. */
	record Within(UnderScopes scope, RelatedTo related) implements Alternative {
	}

	static AccessFilter relatedTo(String relation, UUID subject) {
		return new AnyOf(List.of(new RelatedTo(relation, subject)));
	}

	default boolean isNothing() {
		return this instanceof Nothing;
	}

	default boolean isEverything() {
		return this instanceof Everything;
	}

	/**
	 * For a store that only understands ownership: the one subject whose own records are allowed, or empty when every
	 * record is allowed. Any other shape is refused with {@link #unsupported}, so a store never widens a filter it does
	 * not understand. Call it only after {@link #isNothing} was ruled out.
	 */
	default Optional<UUID> ownerOnly() {
		return switch (this) {
			case Everything everything -> Optional.empty();
			case AnyOf(List<Alternative> alternatives) when alternatives.size() == 1
					&& alternatives.getFirst() instanceof RelatedTo(String relation, UUID subject)
					&& ResourceRef.OWNER.equals(relation) -> Optional.of(subject);
			default -> throw unsupported(this);
		};
	}

	static IllegalStateException unsupported(AccessFilter filter) {
		return new IllegalStateException("This store cannot apply the access filter " + filter
				+ "; refusing rather than listing too much");
	}

}
