package com.kibootia.backend.access.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.kibootia.backend.platform.authorization.AccessFilter;
import com.kibootia.backend.platform.authorization.Decision;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.PolicyDecisionPoint;
import com.kibootia.backend.platform.authorization.Principal;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.authorization.Reason;
import com.kibootia.backend.platform.authorization.ResourceRef;
import com.kibootia.backend.platform.authorization.ResourceRule;
import com.kibootia.backend.platform.authorization.ScopeType;

/**
 * The Java evaluation behind the decision point (ADR 0027, contract version 2 of ADR 0055, the grant model of ADR 0054).
 *
 * <p>The combination rule, in order:
 * <ol>
 * <li>An action must be declared; anything else is a programming error and throws.</li>
 * <li>The system may do anything, in the tenant it runs in. It is a principal created only by
 * {@code Authorization#runAsSystem}, with a recorded reason.</li>
 * <li>A user who has not verified their email address holds only the actions marked
 * {@code allowedBeforeVerification} (ADR 0041).</li>
 * <li>The user's grants for the action are collected from all their roles. Any deny grant decides
 * ({@link Reason#DENIED_BY_GRANT}). With no allow grant: {@link Reason#NO_GRANT}.</li>
 * <li>For one record: a record of another tenant is refused; then an allow grant must reach the record, either with
 * reach {@code all} or by a relation the user has to it ({@link Reason#OUT_OF_REACH} otherwise).</li>
 * <li>Every module rule that applies is consulted, and any objection refuses. A rule can only narrow: it is never
 * consulted where grants refused. A rule that throws refuses, as {@link Reason#EVALUATION_ERROR}.</li>
 * </ol>
 *
 * <p><strong>Scope nodes</strong> (ADR 0073). A grant is held for the whole organization or at one node. Without a record,
 * and for records of a type that does not lie in scope nodes, only grants for the whole organization count. For a record
 * of a scoped type:
 * <ul>
 * <li>a deny held at a node refuses every record lying in that node or anywhere below it;</li>
 * <li>an allow held at a node reaches a record lying directly in the node, and one lying below it when the node's type
 * inherits, the action allows it and no node on the way stops inheriting;</li>
 * <li>an allow for the whole organization reaches every record, except that one for <em>every</em> record does not reach
 * a record all of whose nodes are cut off from above. A grant by relation is not cut off: it is about the person and the
 * record, not about rank.</li>
 * </ul>
 *
 * <p>Without a record (an action on the collection) any allow grant allows, and then the rules that apply to the action
 * without a record are consulted the same way. A list ({@link #filter}) is refused entirely when such a rule objects.
 * The decision names the grant that decided, for example {@code notes.notes.update/relation:owner}.
 */
public final class DefaultDecisionPoint implements PolicyDecisionPoint {

	private static final Logger log = LoggerFactory.getLogger(DefaultDecisionPoint.class);

	/** Prefer naming the widest grant: the organization before a node, "all" before any relation, relations by name. */
	private static final Comparator<HeldGrant> WIDEST_FIRST = Comparator
		.comparing((HeldGrant held) -> !held.isForTheOrganization())
		.thenComparing((held) -> !(held.grant().reach() instanceof Reach.All))
		.thenComparing((held) -> held.grant().reach().code())
		.thenComparing((held) -> String.valueOf(held.node()));

	private final PermissionRegistry registry;

	private final PermissionSource source;

	private final List<ResourceRule> rules;

	public DefaultDecisionPoint(PermissionRegistry registry, PermissionSource source, List<ResourceRule> rules) {
		this.registry = registry;
		this.source = source;
		this.rules = List.copyOf(rules);
	}

	/** A user's grants for one action: the denies, and the allows sorted widest first. */
	private record Held(List<HeldGrant> denies, List<HeldGrant> allows) {

		Optional<HeldGrant> organizationDeny() {
			return this.denies.stream().filter(HeldGrant::isForTheOrganization).findFirst();
		}

		/** Only what counts where no scope node is in question. */
		Held forTheOrganizationOnly() {
			return new Held(this.denies.stream().filter(HeldGrant::isForTheOrganization).toList(),
					this.allows.stream().filter(HeldGrant::isForTheOrganization).toList());
		}

	}

	/** The ancestor relation of the nodes one record lies in. */
	private record Placement(UUID organization, Set<UUID> nodes, List<ScopeLink> links) {

		/** Whether one of the record's nodes is the node, or lies below it. */
		boolean under(UUID node) {
			return this.links.stream().anyMatch((link) -> link.ancestor().equals(node));
		}

		/** Whether a grant for every record held for the whole organization is cut off from this record. */
		boolean cutOffFromTheTop() {
			return !this.nodes.isEmpty() && this.links.stream()
				.noneMatch((link) -> link.ancestor().equals(this.organization) && !link.sealed());
		}

	}

	@Override
	public Decision decide(Principal principal, String action, ResourceRef resource) {
		requireRegistered(action);
		if (principal instanceof Principal.System) {
			return Decision.of(Reason.SYSTEM, "system");
		}
		Principal.User user = (Principal.User) principal;
		if (!user.emailVerified() && !this.registry.isAllowedBeforeVerification(action)) {
			return Decision.of(Reason.EMAIL_NOT_VERIFIED);
		}
		if (resource == null) {
			Held held = heldBy(user, action).forTheOrganizationOnly();
			if (!held.denies().isEmpty()) {
				return denied(held.denies().getFirst());
			}
			if (held.allows().isEmpty()) {
				return Decision.of(Reason.NO_GRANT);
			}
			return narrowed(principal, action, null).orElseGet(() -> granted(held.allows().getFirst()));
		}
		boolean scoped = this.registry.isScopedAction(action);
		Held all = heldBy(user, action);
		Held held = scoped ? all : all.forTheOrganizationOnly();
		if (held.organizationDeny().isPresent()) {
			return denied(held.organizationDeny().get());
		}
		if (held.allows().isEmpty()) {
			return Decision.of(Reason.NO_GRANT);
		}
		if (!user.tenantId().equals(resource.tenantId())) {
			return Decision.of(Reason.OTHER_TENANT);
		}
		Placement placement = placement(user.tenantId(), scoped ? resource.scopes() : Set.of());
		Optional<HeldGrant> deny = held.denies().stream().filter((entry) -> placement.under(entry.node())).findFirst();
		if (deny.isPresent()) {
			return denied(deny.get());
		}
		Optional<HeldGrant> reaching = held.allows()
			.stream()
			.filter((entry) -> reaches(entry, action, placement) && relates(entry.grant(), user, resource))
			.findFirst();
		if (reaching.isEmpty()) {
			return Decision.of(Reason.OUT_OF_REACH, describe(held.allows().getFirst()));
		}
		return narrowed(principal, action, resource).orElseGet(() -> granted(reaching.get()));
	}

	@Override
	public Decision decideIn(Principal principal, String action, UUID scopeNode) {
		requireRegistered(action);
		if (principal instanceof Principal.System) {
			return Decision.of(Reason.SYSTEM, "system");
		}
		Principal.User user = (Principal.User) principal;
		if (!user.emailVerified() && !this.registry.isAllowedBeforeVerification(action)) {
			return Decision.of(Reason.EMAIL_NOT_VERIFIED);
		}
		Held held = heldBy(user, action);
		if (held.organizationDeny().isPresent()) {
			return denied(held.organizationDeny().get());
		}
		if (held.allows().isEmpty()) {
			return Decision.of(Reason.NO_GRANT);
		}
		Placement placement = placement(user.tenantId(), Set.of(scopeNode));
		// A node of another tenant, or none at all, has no ancestors here: not even the organization. A deleted node takes
		// nothing new.
		if (!placement.under(scopeNode) || !this.source.isLive(user.tenantId(), scopeNode)) {
			return Decision.of(Reason.OUT_OF_REACH);
		}
		Optional<HeldGrant> deny = held.denies().stream().filter((entry) -> placement.under(entry.node())).findFirst();
		if (deny.isPresent()) {
			return denied(deny.get());
		}
		Optional<HeldGrant> reaching = held.allows()
			.stream()
			.filter((entry) -> entry.grant().reach() instanceof Reach.All && reaches(entry, action, placement))
			.findFirst();
		if (reaching.isEmpty()) {
			return Decision.of(Reason.OUT_OF_REACH, describe(held.allows().getFirst()));
		}
		return narrowed(principal, action, null).orElseGet(() -> granted(reaching.get()));
	}

	/**
	 * Whether this one grant has a say at the node, allowing or denying, by the same rules the decisions follow. For
	 * explaining a decision, never for making one: it looks at one grant alone.
	 */
	public boolean appliesAt(UUID tenantId, HeldGrant held, String action, UUID node) {
		Placement placement = placement(tenantId, Set.of(node));
		if (!held.grant().allows()) {
			return held.isForTheOrganization() || placement.under(held.node());
		}
		return reaches(held, action, placement);
	}

	@Override
	public AccessFilter filter(Principal principal, String action) {
		requireRegistered(action);
		if (principal instanceof Principal.System) {
			return AccessFilter.EVERYTHING;
		}
		Principal.User user = (Principal.User) principal;
		if (!user.emailVerified() && !this.registry.isAllowedBeforeVerification(action)) {
			return AccessFilter.NOTHING;
		}
		boolean scoped = this.registry.isScopedAction(action);
		Held all = heldBy(user, action);
		Held held = scoped ? all : all.forTheOrganizationOnly();
		if (held.organizationDeny().isPresent() || held.allows().isEmpty()) {
			return AccessFilter.NOTHING;
		}
		// A rule that refuses the action on the collection refuses the whole list.
		if (narrowed(principal, action, null).isPresent()) {
			return AccessFilter.NOTHING;
		}
		AccessFilter allowed = allowedBy(user, action, scoped, held.allows());
		Set<UUID> deniedNodes = held.denies().stream().map(HeldGrant::node).collect(Collectors.toSet());
		return deniedNodes.isEmpty() ? allowed : new AccessFilter.Except(allowed, deniedNodes);
	}

	/** The records the allow grants reach, as a filter that says the same as {@link #reaches} says record by record. */
	private AccessFilter allowedBy(Principal.User user, String action, boolean scoped, List<HeldGrant> allows) {
		Set<AccessFilter.Alternative> alternatives = new LinkedHashSet<>();
		Set<UUID> exact = new LinkedHashSet<>();
		Set<UUID> subtrees = new LinkedHashSet<>();
		for (HeldGrant held : allows) {
			if (held.isForTheOrganization()) {
				if (held.grant().reach() instanceof Reach.Relation(String relation)) {
					alternatives.add(new AccessFilter.RelatedTo(relation, user.id()));
				}
				else if (!scoped || !this.source.hasSealedNodes(user.tenantId())) {
					return AccessFilter.EVERYTHING;
				}
				else {
					alternatives.add(new AccessFilter.Unscoped());
					subtrees.add(user.tenantId());
				}
				continue;
			}
			boolean downwards = passesDown(held, action);
			if (held.grant().reach() instanceof Reach.Relation(String relation)) {
				Set<UUID> node = Set.of(held.node());
				alternatives.add(new AccessFilter.Within(
						new AccessFilter.UnderScopes(downwards ? Set.of() : node, downwards ? node : Set.of()),
						new AccessFilter.RelatedTo(relation, user.id())));
			}
			else {
				(downwards ? subtrees : exact).add(held.node());
			}
		}
		if (!exact.isEmpty() || !subtrees.isEmpty()) {
			exact.removeAll(subtrees);
			alternatives.add(new AccessFilter.UnderScopes(exact, subtrees));
		}
		return new AccessFilter.AnyOf(List.copyOf(alternatives));
	}

	@Override
	public boolean isOnRecord(String action) {
		return this.registry.isOnRecord(action);
	}

	@Override
	public boolean isSensitive(String action) {
		return this.registry.isSensitive(action);
	}

	private Held heldBy(Principal.User user, String action) {
		List<HeldGrant> denies = new ArrayList<>();
		List<HeldGrant> allows = new ArrayList<>();
		for (HeldGrant held : this.source.grantsOf(user)) {
			if (!held.grant().action().equals(action) || !this.registry.isValid(held.grant())) {
				continue;
			}
			(held.grant().allows() ? allows : denies).add(held);
		}
		denies.sort(WIDEST_FIRST);
		allows.sort(WIDEST_FIRST);
		return new Held(denies, allows);
	}

	private Placement placement(UUID tenant, Set<UUID> nodes) {
		return new Placement(tenant, nodes, nodes.isEmpty() ? List.of() : this.source.ancestorsOf(tenant, nodes));
	}

	/**
	 * Whether a role given at the node can reach below it for this action. What administrators keep (the actions needed
	 * to repair who may do what) always does: otherwise a node could be left that nobody above can administer.
	 */
	private boolean passesDown(HeldGrant held, String action) {
		return this.registry.isKeptByAdministrators(action) || (this.registry.isInheritedDownScopes(action)
				&& this.registry.scopeType(held.nodeType()).map(ScopeType::inherits).orElse(false));
	}

	/** Whether the grant, where it is held, reaches the place the record lies in. */
	private boolean reaches(HeldGrant held, String action, Placement placement) {
		boolean administrative = this.registry.isKeptByAdministrators(action);
		if (held.isForTheOrganization()) {
			return administrative || !(held.grant().reach() instanceof Reach.All) || !placement.cutOffFromTheTop();
		}
		boolean downwards = passesDown(held, action);
		return placement.links()
			.stream()
			.anyMatch((link) -> link.ancestor().equals(held.node())
					&& (link.depth() == 0 || (downwards && (administrative || !link.sealed()))));
	}

	/** Whether the record is one the grant's reach covers: every record, or one the user is related to. */
	private static boolean relates(Grant grant, Principal.User user, ResourceRef resource) {
		return switch (grant.reach()) {
			case Reach.All all -> true;
			case Reach.Relation(String relation) -> resource.hasRelation(relation, user.id());
		};
	}

	/** The grant, and the node it is held at when it is not held for the whole organization. */
	private static String describe(HeldGrant held) {
		return held.isForTheOrganization() ? held.grant().describe() : held.grant().describe() + " in " + held.node();
	}

	private static Decision granted(HeldGrant held) {
		return Decision.of(Reason.GRANTED, describe(held));
	}

	private static Decision denied(HeldGrant held) {
		return Decision.of(Reason.DENIED_BY_GRANT, describe(held));
	}

	/** The first objection of the rules that apply, as a refusal; empty when none objects. */
	private Optional<Decision> narrowed(Principal principal, String action, ResourceRef resource) {
		for (ResourceRule rule : this.rules) {
			try {
				if (!rule.appliesTo((resource != null) ? resource.type() : null, action)) {
					continue;
				}
				Optional<String> objection = rule.objection(principal, action, resource);
				if (objection.isPresent()) {
					log.debug("Rule {} refuses {} on {}: {}", rule.name(), action, resource, objection.get());
					return Optional.of(Decision.of(Reason.REFUSED_BY_RULE, rule.name()));
				}
			}
			catch (RuntimeException ex) {
				log.error("Rule {} failed while deciding {} on {}; refusing", rule.name(), action, resource, ex);
				return Optional.of(Decision.of(Reason.EVALUATION_ERROR, rule.name()));
			}
		}
		return Optional.empty();
	}

	private void requireRegistered(String action) {
		if (!this.registry.isRegistered(action)) {
			throw new IllegalStateException("'" + action + "' is not a declared permission");
		}
	}

}
