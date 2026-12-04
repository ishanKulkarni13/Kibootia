package com.kibootia.backend.access.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.kibootia.backend.platform.authorization.AccessFilter;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.Permission;
import com.kibootia.backend.platform.authorization.Principal;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.authorization.Reason;
import com.kibootia.backend.platform.authorization.ResourceRef;
import com.kibootia.backend.platform.authorization.ResourceType;
import com.kibootia.backend.platform.authorization.ScopeType;

import static org.assertj.core.api.Assertions.assertThat;

/** What a grant held at a scope node reaches (ADR 0073), on a small tree. */
class ScopedDecisionTest {

	private static final UUID TENANT = new UUID(1, 0);

	private static final UUID ALICE = new UUID(2, 1);

	/** organization > faculty > department > class; faculty > closed (cut off); organization > project > part. */
	private static final UUID FACULTY = new UUID(3, 1);

	private static final UUID DEPARTMENT = new UUID(3, 2);

	private static final UUID CLASS = new UUID(3, 3);

	private static final UUID SIBLING = new UUID(3, 4);

	private static final UUID CLOSED = new UUID(3, 5);

	private static final UUID PROJECT = new UUID(3, 6);

	private static final UUID PART = new UUID(3, 7);

	private static final String PAPER = "papers.paper";

	private static final String VIEW = "papers.papers.view";

	private static final String SIGN = "papers.papers.sign";

	private static final String CREATE = "papers.papers.create";

	private static final String PAD_VIEW = "pads.pads.view";

	private static final PermissionRegistry REGISTRY = new PermissionRegistry(
			List.of(Permission.onRecord(VIEW, PAPER, "View"),
					Permission.onRecord(SIGN, PAPER, "Sign").notInheritedDownScopes(),
					Permission.onCollection(CREATE, "Create"), Permission.onRecord(PAD_VIEW, "pads.pad", "View pads")),
			List.of(ResourceType.of(PAPER, "A paper", ResourceRef.OWNER).inScopes(),
					ResourceType.of("pads.pad", "A pad, which lies in no place", ResourceRef.OWNER)),
			List.of(ScopeType.of("org.faculty", "Faculty").inheriting(),
					ScopeType.of("org.department", "Department").under("org.faculty", "org.department").inheriting(),
					ScopeType.of("org.project", "Project").under(ScopeType.ROOT, "org.project")));

	/** The tree as parent links; the root is the tenant. */
	private static final Map<UUID, UUID> PARENTS = Map.of(FACULTY, TENANT, DEPARTMENT, FACULTY, CLASS, DEPARTMENT,
			SIBLING, FACULTY, CLOSED, FACULTY, PROJECT, TENANT, PART, PROJECT);

	private static final Set<UUID> CUT_OFF = Set.of(CLOSED);

	private final Set<HeldGrant> held = new LinkedHashSet<>();

	private final DefaultDecisionPoint point = new DefaultDecisionPoint(REGISTRY, new PermissionSource() {

		@Override
		public Set<HeldGrant> grantsOf(Principal.User user) {
			return ScopedDecisionTest.this.held;
		}

		@Override
		public List<ScopeLink> ancestorsOf(UUID tenantId, Set<UUID> nodes) {
			List<ScopeLink> links = new ArrayList<>();
			for (UUID node : nodes) {
				boolean sealed = false;
				int depth = 0;
				for (UUID at = node; at != null; at = PARENTS.get(at)) {
					links.add(new ScopeLink(at, node, depth++, sealed));
					sealed = sealed || CUT_OFF.contains(at);
				}
			}
			return links;
		}

		@Override
		public boolean hasSealedNodes(UUID tenantId) {
			return true;
		}

	}, List.of());

	private static final Map<UUID, String> TYPES = new LinkedHashMap<>(Map.of(FACULTY, "org.faculty", DEPARTMENT,
			"org.department", PROJECT, "org.project", PART, "org.project"));

	private void holds(Grant grant) {
		this.held.add(HeldGrant.forTheOrganization(grant));
	}

	private void holdsAt(UUID node, Grant grant) {
		this.held.add(new HeldGrant(grant, node, TYPES.get(node)));
	}

	private Reason decide(String action, UUID... nodes) {
		ResourceRef paper = ResourceRef.of(PAPER, UUID.randomUUID(), TENANT).inScopes(List.of(nodes));
		return this.point.decide(alice(), action, paper).reason();
	}

	private static Principal.User alice() {
		return new Principal.User(ALICE, TENANT, true);
	}

	@Test
	@DisplayName("a role at a node reaches that node and below, never a sibling, above, or outside the tree")
	void downwardsOnly() {
		holdsAt(DEPARTMENT, Grant.allow(VIEW, Reach.ALL));

		assertThat(decide(VIEW, DEPARTMENT)).isEqualTo(Reason.GRANTED);
		assertThat(decide(VIEW, CLASS)).isEqualTo(Reason.GRANTED);
		assertThat(decide(VIEW, SIBLING)).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(decide(VIEW, FACULTY)).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(decide(VIEW, PROJECT)).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(decide(VIEW)).as("a record of the organization").isEqualTo(Reason.OUT_OF_REACH);
		assertThat(decide(VIEW, SIBLING, CLASS)).as("one of its places is enough").isEqualTo(Reason.GRANTED);
	}

	@Test
	@DisplayName("a type that does not inherit, and an action that opts out, reach the node itself only")
	void noInheritance() {
		holdsAt(PROJECT, Grant.allow(VIEW, Reach.ALL));
		holdsAt(FACULTY, Grant.allow(SIGN, Reach.ALL));

		assertThat(decide(VIEW, PROJECT)).isEqualTo(Reason.GRANTED);
		assertThat(decide(VIEW, PART)).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(decide(SIGN, FACULTY)).isEqualTo(Reason.GRANTED);
		assertThat(decide(SIGN, DEPARTMENT)).isEqualTo(Reason.OUT_OF_REACH);
	}

	@Test
	@DisplayName("a node cut off from above stops roles for every record, not relations, and not its own roles")
	void cutOff() {
		holdsAt(FACULTY, Grant.allow(VIEW, Reach.ALL));
		assertThat(decide(VIEW, CLOSED)).isEqualTo(Reason.OUT_OF_REACH);

		holds(Grant.allow(VIEW, Reach.ALL));
		assertThat(decide(VIEW, CLOSED)).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(decide(VIEW, CLASS)).isEqualTo(Reason.GRANTED);
		assertThat(decide(VIEW)).isEqualTo(Reason.GRANTED);

		holds(Grant.allow(VIEW, Reach.owner()));
		ResourceRef own = ResourceRef.of(PAPER, UUID.randomUUID(), TENANT).ownedBy(ALICE).inScopes(List.of(CLOSED));
		assertThat(this.point.decide(alice(), VIEW, own).allowed()).isTrue();

		holdsAt(CLOSED, Grant.allow(VIEW, Reach.ALL));
		assertThat(decide(VIEW, CLOSED)).isEqualTo(Reason.GRANTED);
	}

	@Test
	@DisplayName("a deny at a node takes the action away there and everywhere below, cut off or not, and nowhere else")
	void denyBelow() {
		holds(Grant.allow(VIEW, Reach.ALL));
		holdsAt(CLOSED, Grant.allow(VIEW, Reach.ALL));
		holdsAt(FACULTY, Grant.deny(VIEW));

		assertThat(decide(VIEW, CLASS)).isEqualTo(Reason.DENIED_BY_GRANT);
		assertThat(decide(VIEW, CLOSED)).isEqualTo(Reason.DENIED_BY_GRANT);
		assertThat(decide(VIEW, PROJECT, SIBLING)).as("one denied place is enough").isEqualTo(Reason.DENIED_BY_GRANT);
		assertThat(decide(VIEW, PROJECT)).isEqualTo(Reason.GRANTED);
	}

	@Test
	@DisplayName("only roles for the whole organization count without a record or for a type that has no places")
	void unscopedQuestions() {
		holdsAt(FACULTY, Grant.allow(CREATE, Reach.ALL));
		holdsAt(FACULTY, Grant.allow(PAD_VIEW, Reach.ALL));

		assertThat(this.point.decide(alice(), CREATE, null).reason()).isEqualTo(Reason.NO_GRANT);
		ResourceRef pad = ResourceRef.of("pads.pad", UUID.randomUUID(), TENANT).inScopes(List.of(FACULTY));
		assertThat(this.point.decide(alice(), PAD_VIEW, pad).reason()).isEqualTo(Reason.NO_GRANT);
		assertThat(this.point.filter(alice(), PAD_VIEW)).isEqualTo(AccessFilter.NOTHING);
	}

	@Test
	@DisplayName("an action inside a node is decided like a record that lies there")
	void insideANode() {
		holdsAt(FACULTY, Grant.allow(CREATE, Reach.ALL));

		assertThat(this.point.decideIn(alice(), CREATE, DEPARTMENT).allowed()).isTrue();
		assertThat(this.point.decideIn(alice(), CREATE, PROJECT).reason()).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(this.point.decideIn(alice(), CREATE, TENANT).reason()).isEqualTo(Reason.OUT_OF_REACH);
		assertThat(this.point.decideIn(alice(), CREATE, new UUID(9, 9)).reason()).isEqualTo(Reason.OUT_OF_REACH);
	}

	@Test
	@DisplayName("the list filter names the same places")
	void filters() {
		holdsAt(FACULTY, Grant.allow(VIEW, Reach.ALL));
		holdsAt(PROJECT, Grant.allow(VIEW, Reach.ALL));
		assertThat(this.point.filter(alice(), VIEW)).isEqualTo(new AccessFilter.AnyOf(
				List.of(new AccessFilter.UnderScopes(Set.of(PROJECT), Set.of(FACULTY)))));

		holds(Grant.allow(VIEW, Reach.ALL));
		holdsAt(DEPARTMENT, Grant.deny(VIEW));
		AccessFilter filter = this.point.filter(alice(), VIEW);
		assertThat(filter).isInstanceOfSatisfying(AccessFilter.Except.class, (except) -> {
			assertThat(except.deniedSubtrees()).containsExactly(DEPARTMENT);
			assertThat(((AccessFilter.AnyOf) except.allowed()).alternatives()).contains(new AccessFilter.Unscoped(),
					new AccessFilter.UnderScopes(Set.of(PROJECT), Set.of(FACULTY, TENANT)));
		});
	}

}
