package com.kibootia.backend.access;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.test.context.TestPropertySource;

import com.kibootia.backend.AdminApiTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Only an administrator acts on an administrator, taking away is checked like giving, and no deny grant can lock the
 * administrators out of repairing roles and accounts (ADR 0071). Run with deny grants on, which is where most of the
 * ways to misuse them are.
 */
@TestPropertySource(properties = "kibootia.access.deny-grants-enabled=true")
class AdministratorProtectionIT extends AdminApiTest {

	private static String deny(String action) {
		return "[{\"action\":\"" + action + "\",\"reach\":\"all\",\"effect\":\"DENY\"}]";
	}

	private static String roleBody(String name, String grantsJson) {
		return "{\"name\":\"" + name + "\",\"description\":\"\",\"grants\":" + grantsJson + "}";
	}

	private String denyRole(String name, String action) throws Exception {
		return read(post(admin(), "/api/v1/roles", roleBody(name, deny(action))).andExpect(status().isCreated()), "$.id");
	}

	private static String rolesBody(String... roleIds) {
		return "{\"roleIds\":[" + (roleIds.length == 0 ? "" : "\"" + String.join("\",\"", roleIds) + "\"") + "]}";
	}

	/** Alice may view, edit and assign roles, and is not an administrator. */
	private String helpdesk() throws Exception {
		ensureAdmin();
		signIn(ALICE);
		String helpdesk = createRole("Helpdesk", "access.roles.view", "access.roles.manage", "access.roles.assign");
		setRoles(ALICE, builtInRoleId("USER"), helpdesk);
		return helpdesk;
	}

	// --- deny grants cannot be turned on administrators --------------------------------------------------------------

	@Test
	@DisplayName("a non-administrator cannot give an administrator a role that denies role management")
	void noDenyOnAnAdministrator() throws Exception {
		helpdesk();
		String body = roleBody("No role management", deny("access.roles.manage"));
		String lockOut = read(post(user(ALICE), "/api/v1/roles", body).andExpect(status().isCreated()), "$.id");

		put(user(ALICE), "/api/v1/users/" + ADMIN + "/roles",
				rolesBody(builtInRoleId("ADMIN"), builtInRoleId("USER"), lockOut))
			.andExpect(status().isForbidden());

		post(admin(), "/api/v1/roles", roleBody("Still possible", "[]")).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("a deny of an administration action is ignored for an administrator, however it got there")
	void existingDenyCannotLockAnAdministratorOut() throws Exception {
		ensureAdmin();
		String lockOut = denyRole("No role management", "access.roles.manage");
		String noDisable = denyRole("No disabling", "identity.users.disable");

		// The administrator holds both: the deny of an action the administrator keeps changes nothing for them.
		setRoles(ADMIN, builtInRoleId("ADMIN"), builtInRoleId("USER"), lockOut, noDisable);
		post(admin(), "/api/v1/roles", roleBody("Still possible", "[]")).andExpect(status().isCreated());
		signIn(BOB);
		post(admin(), "/api/v1/users/" + BOB + "/disable", null).andExpect(status().isOk());
		get(admin(), "/api/v1/me")
			.andExpect((result) -> assertThat(result.getResponse().getContentAsString()).contains("access.roles.manage"));

		// For someone who is not an administrator the same deny still decides.
		signIn(ALICE);
		String managers = createRole("Role managers", "access.roles.manage", "access.roles.view");
		setRoles(ALICE, builtInRoleId("USER"), managers, lockOut);
		post(user(ALICE), "/api/v1/roles", roleBody("Refused", "[]")).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("a deny of another action still applies to an administrator, and an administrator can lift it")
	void otherDeniesStillApplyToAdministrators() throws Exception {
		ensureAdmin();
		String noNotes = denyRole("No widget viewing", "widgets.widgets.view");
		setRoles(ADMIN, builtInRoleId("ADMIN"), builtInRoleId("USER"), noNotes);

		get(admin(), "/api/v1/widgets").andExpect(status().isForbidden());
		setRoles(ADMIN, builtInRoleId("ADMIN"), builtInRoleId("USER"));
		get(admin(), "/api/v1/widgets").andExpect(status().isOk());
	}

	@Test
	@DisplayName("nobody gives someone a deny of an action they do not hold for every record")
	void denyNeedsTheDeniedAction() throws Exception {
		helpdesk();
		signIn(BOB);
		String noUserDisable = denyRole("No disabling", "identity.users.disable");

		put(user(ALICE), "/api/v1/users/" + BOB + "/roles", rolesBody(builtInRoleId("USER"), noUserDisable))
			.andExpect(status().isForbidden());
		post(user(ALICE), "/api/v1/roles", roleBody("Mine", deny("identity.users.disable")))
			.andExpect(status().isForbidden());
		// Holding it only for their own records is not enough to deny it, which reaches every record.
		post(user(ALICE), "/api/v1/roles", roleBody("Mine too", deny("widgets.widgets.update")))
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("a restricted person who may assign roles cannot shake off the restricting role")
	void restrictionCannotBeRemovedByTheRestricted() throws Exception {
		String helpdesk = helpdesk();
		String noWidgets = denyRole("No widget creating", "widgets.widgets.create");
		setRoles(ALICE, builtInRoleId("USER"), helpdesk, noWidgets);

		put(user(ALICE), "/api/v1/users/" + ALICE + "/roles", rolesBody(builtInRoleId("USER"), helpdesk))
			.andExpect(status().isForbidden());
		post(user(ALICE), "/api/v1/widgets", "{\"name\":\"x\"}").andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("a role editor cannot lift a deny, or take out an allow, of an action they do not hold")
	void editingCannotLiftADeny() throws Exception {
		helpdesk();
		String noDisable = denyRole("No disabling", "identity.users.disable");
		String disablers = createRole("Disablers", "identity.users.disable");

		put(user(ALICE), "/api/v1/roles/" + noDisable,
				"{\"name\":\"No disabling\",\"description\":\"\",\"grants\":[],\"version\":0}")
			.andExpect(status().isForbidden());
		put(user(ALICE), "/api/v1/roles/" + disablers,
				"{\"name\":\"Disablers\",\"description\":\"\",\"grants\":[],\"version\":0}")
			.andExpect(status().isForbidden());

		put(admin(), "/api/v1/roles/" + noDisable,
				"{\"name\":\"No disabling\",\"description\":\"\",\"grants\":[],\"version\":0}")
			.andExpect(status().isOk());
	}

	@Test
	@DisplayName("only an administrator can add a deny to a role an administrator holds, the user role included")
	void noDenyThroughARoleAnAdministratorHolds() throws Exception {
		helpdesk();
		String userRole = builtInRoleId("USER");
		String version = read(get(admin(), "/api/v1/roles/" + userRole), "$.version");
		String grantsNow = new tools.jackson.databind.ObjectMapper()
			.writeValueAsString((Object) com.jayway.jsonpath.JsonPath.read(
					get(admin(), "/api/v1/roles/" + userRole).andReturn().getResponse().getContentAsString(), "$.grants"));
		String denied = grantsNow.substring(0, grantsNow.length() - 1)
				+ ",{\"action\":\"widgets.widgets.create\",\"reach\":\"all\",\"effect\":\"DENY\"}]";
		String body = "{\"name\":\"User\",\"description\":\"\",\"grants\":" + denied + ",\"version\":" + version + "}";

		put(user(ALICE), "/api/v1/roles/" + userRole, body).andExpect(status().isForbidden());
		put(admin(), "/api/v1/roles/" + userRole, body).andExpect(status().isOk());
	}

	// --- the administrator role --------------------------------------------------------------------------------------

	@Test
	@DisplayName("someone who may assign roles cannot take the administrator role away, or change an administrator's roles")
	void onlyAnAdministratorChangesAnAdministrator() throws Exception {
		String helpdesk = helpdesk();
		signIn(SECOND_ADMIN);
		setRoles(SECOND_ADMIN, builtInRoleId("USER"), builtInRoleId("ADMIN"));

		put(user(ALICE), "/api/v1/users/" + SECOND_ADMIN + "/roles", rolesBody(builtInRoleId("USER")))
			.andExpect(status().isForbidden());
		put(user(ALICE), "/api/v1/users/" + SECOND_ADMIN + "/roles",
				rolesBody(builtInRoleId("USER"), builtInRoleId("ADMIN"), helpdesk))
			.andExpect(status().isForbidden());
		// Asking for exactly what they already have changes nothing and is allowed.
		put(user(ALICE), "/api/v1/users/" + SECOND_ADMIN + "/roles",
				rolesBody(builtInRoleId("USER"), builtInRoleId("ADMIN")))
			.andExpect(status().isOk());

		setRoles(SECOND_ADMIN, builtInRoleId("USER"));
		get(user(SECOND_ADMIN), "/api/v1/roles").andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("taking a role away needs what it carries, unless the caller is an administrator")
	void removalIsCheckedLikeAssignment() throws Exception {
		String helpdesk = helpdesk();
		signIn(BOB);
		String disablers = createRole("Disablers", "identity.users.disable");
		setRoles(BOB, builtInRoleId("USER"), disablers);

		put(user(ALICE), "/api/v1/users/" + BOB + "/roles", rolesBody(builtInRoleId("USER")))
			.andExpect(status().isForbidden());
		put(user(ALICE), "/api/v1/users/" + BOB + "/roles", rolesBody(builtInRoleId("USER"), disablers, helpdesk))
			.andExpect(status().isOk());
		put(user(ALICE), "/api/v1/users/" + BOB + "/roles", rolesBody(builtInRoleId("USER"), disablers))
			.andExpect(status().isOk());
		setRoles(BOB, builtInRoleId("USER"));
	}

	// --- accounts of administrators ----------------------------------------------------------------------------------

	@Test
	@DisplayName("only an administrator can disable, enable, delete, restore or erase an administrator")
	void onlyAnAdministratorActsOnAnAdministratorsAccount() throws Exception {
		ensureAdmin();
		signIn(ALICE);
		signIn(SECOND_ADMIN);
		makeAdministrator(SECOND_ADMIN);
		String managers = createRole("User managers", "identity.users.disable", "identity.users.delete",
				"identity.users.restore", "identity.users.erase");
		setRoles(ALICE, builtInRoleId("USER"), managers);
		UUID target = SECOND_ADMIN;

		post(user(ALICE), "/api/v1/users/" + target + "/disable", null).andExpect(status().isForbidden());
		post(admin(), "/api/v1/users/" + target + "/disable", null).andExpect(status().isOk());
		post(user(ALICE), "/api/v1/users/" + target + "/enable", null).andExpect(status().isForbidden());
		post(admin(), "/api/v1/users/" + target + "/enable", null).andExpect(status().isOk());
		delete(user(ALICE), "/api/v1/users/" + target).andExpect(status().isForbidden());
		delete(admin(), "/api/v1/users/" + target).andExpect(status().isNoContent());
		post(user(ALICE), "/api/v1/users/" + target + "/restore", null).andExpect(status().isForbidden());
		post(user(ALICE), "/api/v1/users/" + target + "/erase", null).andExpect(status().isForbidden());
		post(admin(), "/api/v1/users/" + target + "/restore", null).andExpect(status().isOk());

		// An ordinary user is within the user manager's reach, as before.
		signIn(BOB);
		post(user(ALICE), "/api/v1/users/" + BOB + "/disable", null).andExpect(status().isOk());
	}

}
