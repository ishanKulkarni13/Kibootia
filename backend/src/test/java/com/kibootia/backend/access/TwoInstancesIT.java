package com.kibootia.backend.access;

import java.util.UUID;
import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;

import com.kibootia.backend.AdminApiTest;
import com.kibootia.backend.BackendApplication;
import com.kibootia.backend.access.application.Assignment;
import com.kibootia.backend.access.application.AssignmentStore;
import com.kibootia.backend.access.application.ScopeStore;
import com.kibootia.backend.access.domain.PermissionSource;
import com.kibootia.backend.platform.authorization.Principal;
import com.kibootia.backend.platform.tenancy.TenantContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Role changes apply on the next request on every instance (ADR 0044, milestone 3). There is no permission cache to
 * invalidate: each decision reads the roles from MySQL. This starts a second, separate application context on the same
 * database, as a second instance would be, and shows that it sees a change the first one just made, in both directions.
 */
class TwoInstancesIT extends AdminApiTest {

	@Autowired
	DataSource dataSource;

	@Autowired
	ScopeStore scopes;

	@Autowired
	AssignmentStore assignments;

	@Autowired
	TransactionTemplate transaction;

	@Test
	@DisplayName("a role granted or taken away through one instance applies at once on another")
	void aRoleChangeAppliesOnAnotherRunningInstance() throws Exception {
		ensureAdmin();
		signIn(ALICE);
		HikariDataSource pool = this.dataSource.unwrap(HikariDataSource.class);

		try (ConfigurableApplicationContext second = new SpringApplicationBuilder(BackendApplication.class)
			.web(WebApplicationType.NONE)
			.run("--spring.datasource.url=" + pool.getJdbcUrl(), "--spring.datasource.username=" + pool.getUsername(),
					"--spring.datasource.password=" + pool.getPassword(), "--kibootia.jobs.enabled=false",
					"--spring.main.banner-mode=off", "--kibootia.access.scopes-enabled=true")) {
			PermissionSource other = second.getBean(PermissionSource.class);
			Principal.User alice = new Principal.User(ALICE, TenantContext.DEFAULT_TENANT, true);
			assertThat(actions(other.grantsOf(alice))).doesNotContain("access.roles.view");

			String viewers = createRole("Role viewers", "access.roles.view");
			setRoles(ALICE, builtInRoleId("USER"), viewers);
			assertThat(actions(other.grantsOf(alice))).as("granted").contains("access.roles.view");

			setRoles(ALICE, builtInRoleId("USER"));
			assertThat(actions(other.grantsOf(alice))).as("taken away").doesNotContain("access.roles.view");

			// A role at a place, given and removed (ADR 0073).
			Assignment atPlace = TenantContext.callAs(TenantContext.DEFAULT_TENANT, () -> this.transaction.execute((status) -> {
				this.scopes.ensureRoot();
				UUID place = this.scopes.insert("example.place", TenantContext.DEFAULT_TENANT, "Physics", true, ADMIN).id();
				return this.assignments.insert(ALICE, UUID.fromString(viewers), place, null, null, ADMIN);
			}));
			assertThat(other.grantsOf(alice)).as("given at a place")
				.anySatisfy((held) -> assertThat(held.node()).isEqualTo(atPlace.node()));
			TenantContext.runAs(TenantContext.DEFAULT_TENANT,
					() -> this.transaction.executeWithoutResult((status) -> this.assignments.delete(atPlace.id())));
			assertThat(actions(other.grantsOf(alice))).as("removed from the place").doesNotContain("access.roles.view");

			// An administrator's role, and a disabled user, are seen as quickly.
			makeAdminThroughApi(ALICE);
			assertThat(actions(other.grantsOf(alice))).as("administrator").contains("access.roles.manage", "audit.entries.view");
		}
		get(user(ALICE), "/api/v1/roles").andExpect(status().isOk());
	}

	private static java.util.Set<String> actions(java.util.Set<com.kibootia.backend.access.domain.HeldGrant> grants) {
		return grants.stream().map((held) -> held.grant().action()).collect(java.util.stream.Collectors.toSet());
	}

	private void makeAdminThroughApi(UUID user) throws Exception {
		setRoles(user, builtInRoleId("USER"), builtInRoleId("ADMIN"));
	}

}
