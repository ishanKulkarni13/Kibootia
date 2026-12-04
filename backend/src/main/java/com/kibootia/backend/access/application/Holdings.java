package com.kibootia.backend.access.application;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.kibootia.backend.access.domain.DefaultDecisionPoint;
import com.kibootia.backend.access.domain.HeldGrant;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.access.domain.PermissionSource;
import com.kibootia.backend.access.domain.ScopeLink;
import com.kibootia.backend.platform.authorization.Principal;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * What a user may hand on at a place, for the "only what you hold" rule (ADR 0054, rule 7; ADR 0073). A role held higher
 * up counts only where it actually reaches, by the rules decisions follow: otherwise someone could give themselves, at a
 * place below, what their own role stops short of. For an administrator of the place it counts wherever it is held
 * above, because they could give themselves the administrator role there anyway. A deny anywhere on the same line, above
 * or below, means the user does not hold the action there: what is given at a node also applies below it.
 */
@Component
class Holdings {

	private final PermissionSource source;

	private final PermissionRegistry registry;

	Holdings(PermissionSource source, PermissionRegistry registry) {
		this.source = source;
		this.registry = registry;
	}

	/**
	 * The reaches the user holds for the action at the node. The tenant's ID means the organization.
	 *
	 * @param administers whether the user is an administrator of the node
	 */
	Set<Reach> heldAt(UUID userId, String action, UUID node, boolean administers) {
		UUID organization = TenantContext.require();
		List<HeldGrant> grants = this.source.grantsOf(new Principal.User(userId, organization, true))
			.stream()
			.filter((held) -> held.grant().action().equals(action) && this.registry.isValid(held.grant()))
			.toList();
		Set<UUID> nodes = grants.stream()
			.filter((held) -> !held.isForTheOrganization())
			.map(HeldGrant::node)
			.collect(Collectors.toSet());
		if (!node.equals(organization)) {
			nodes.add(node);
		}
		List<ScopeLink> links = nodes.isEmpty() ? List.of() : this.source.ancestorsOf(organization, nodes);
		Set<UUID> above = links.stream()
			.filter((link) -> link.descendant().equals(node))
			.map(ScopeLink::ancestor)
			.collect(Collectors.toSet());
		Set<Reach> reaches = new LinkedHashSet<>();
		DefaultDecisionPoint rules = new DefaultDecisionPoint(this.registry, this.source, List.of());
		for (HeldGrant held : grants) {
			boolean onTheWayDown = held.isForTheOrganization() || above.contains(held.node());
			if (!held.grant().allows()) {
				boolean below = !held.isForTheOrganization() && (node.equals(organization) || links.stream()
					.anyMatch((link) -> link.descendant().equals(held.node()) && link.ancestor().equals(node)));
				if (onTheWayDown || below) {
					return Set.of();
				}
			}
			else if (onTheWayDown && (administers || node.equals(organization)
					|| rules.appliesAt(organization, held, action, node))) {
				reaches.add(held.grant().reach());
			}
		}
		return reaches;
	}

}
