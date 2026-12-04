package com.kibootia.backend.access;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import com.kibootia.backend.AdminApiTest;
import com.kibootia.backend.access.application.AssignmentStore;
import com.kibootia.backend.access.application.RoleStore;
import com.kibootia.backend.access.application.ScopeStore;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.persistence.UuidBytes;
import com.kibootia.backend.platform.tenancy.TenantContext;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Scope nodes switched off, as they are by default, with places and assignments already stored, as after switching off
 * (ADR 0073, rule 18): what was given at a place counts for nothing, what was denied there stays denied. Also a second
 * organization: nothing held there counts here.
 */
@Import(ScopeFixtures.class)
@TestPropertySource(properties = "kibootia.access.deny-grants-enabled=true")
class ScopesSwitchedOffIT extends AdminApiTest {

	private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-7000-8000-000000000002");

	@Autowired
	ScopeStore scopes;

	@Autowired
	AssignmentStore assignments;

	@Autowired
	RoleStore roles;

	@Autowired
	TransactionTemplate transaction;

	@BeforeEach
	void people() throws Exception {
		this.jdbc.update("delete from test_binder_scope");
		this.jdbc.update("delete from test_binder");
		ensureAdmin();
		signIn(ALICE);
	}

	@Test
	@DisplayName("a role at a place allows nothing, a deny there still refuses, and no new place or assignment is taken")
	void switchedOff() throws Exception {
		UUID physics = place(TenantContext.DEFAULT_TENANT);
		UUID reader = role(TenantContext.DEFAULT_TENANT, "Reader", Grant.allow(ScopeFixtures.VIEW, Reach.ALL));
		binder("in physics", physics);
		binder("loose", null);
		give(TenantContext.DEFAULT_TENANT, reader, physics);

		get(user(ALICE), "/api/v1/binders").andExpect(status().isForbidden());
		post(admin(), "/api/v1/users/" + ALICE + "/assignments",
				"{\"roleId\":\"" + reader + "\",\"scopeId\":\"" + physics + "\"}")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("access.scopes_disabled"));
		post(admin(), "/api/v1/scopes", "{\"type\":\"" + ScopeFixtures.FACULTY + "\",\"name\":\"New\"}")
			.andExpect(status().isConflict());

		UUID blocked = role(TenantContext.DEFAULT_TENANT, "Not there", Grant.deny(ScopeFixtures.VIEW));
		setRoles(ALICE, builtInRoleId("USER"), reader.toString());
		give(TenantContext.DEFAULT_TENANT, blocked, physics);
		get(user(ALICE), "/api/v1/binders").andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(1))
			.andExpect(jsonPath("$.titles[0]").value("loose"));
	}

	@Test
	@DisplayName("a role held in another organization, at its top or at a place in it, counts for nothing here")
	void anotherOrganization() throws Exception {
		UUID theirPlace = place(OTHER_ORGANIZATION);
		UUID theirRole = role(OTHER_ORGANIZATION, "Their reader", Grant.allow(ScopeFixtures.VIEW, Reach.ALL));
		give(OTHER_ORGANIZATION, theirRole, OTHER_ORGANIZATION);
		give(OTHER_ORGANIZATION, theirRole, theirPlace);
		binder("ours", null);

		get(user(ALICE), "/api/v1/binders").andExpect(status().isForbidden());
		get(admin(), "/api/v1/scopes/" + theirPlace).andExpect(status().isForbidden());
		get(admin(), "/api/v1/users/" + ALICE + "/assignments").andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.roleId == '" + theirRole + "')]").isEmpty());
	}

	private <T> T inOrganization(UUID organization, java.util.function.Supplier<T> work) {
		return TenantContext.callAs(organization, () -> this.transaction.execute((status) -> work.get()));
	}

	private UUID place(UUID organization) {
		return inOrganization(organization, () -> {
			this.scopes.ensureRoot();
			return this.scopes.insert(ScopeFixtures.FACULTY, organization, "Physics", true, ADMIN).id();
		});
	}

	private UUID role(UUID organization, String name, Grant grant) {
		return inOrganization(organization, () -> this.roles.insert(name, "Test role", Set.of(grant)).id());
	}

	private void give(UUID organization, UUID role, UUID node) {
		inOrganization(organization, () -> this.assignments.insert(ALICE, role, node, null, null, ADMIN));
	}

	private void binder(String title, UUID place) {
		UUID id = UUID.randomUUID();
		byte[] organization = UuidBytes.toBytes(TenantContext.DEFAULT_TENANT);
		this.jdbc.update("insert into test_binder (id, tenant_id, owner_id, title) values (?, ?, ?, ?)",
				UuidBytes.toBytes(id), organization, UuidBytes.toBytes(ADMIN), title);
		if (place != null) {
			this.jdbc.update("insert into test_binder_scope (tenant_id, record_id, scope_node_id) values (?, ?, ?)",
					organization, UuidBytes.toBytes(id), UuidBytes.toBytes(place));
		}
	}

}
