package com.kibootia.backend.access;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.kibootia.backend.AdminApiTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Roles at scope nodes, through the API and the database (milestone 9, ADR 0073). The tree is: faculty Science with the
 * departments Physics and Chemistry, and a department Archive that does not inherit from above.
 */
@Import(ScopeFixtures.class)
@TestPropertySource(properties = { "kibootia.access.scopes-enabled=true", "kibootia.access.deny-grants-enabled=true" })
class ScopesIT extends AdminApiTest {

	private String science;

	private String physics;

	private String chemistry;

	private String archive;

	/** Binder title to ID. */
	private final Map<String, String> binders = new LinkedHashMap<>();

	private String reader;

	@BeforeEach
	void tree() throws Exception {
		this.jdbc.update("delete from test_binder_scope");
		this.jdbc.update("delete from test_binder");
		this.binders.clear();
		ensureAdmin();
		signIn(ALICE);
		signIn(BOB);
		this.science = node(admin(), null, ScopeFixtures.FACULTY, "Science", true);
		this.physics = node(admin(), this.science, ScopeFixtures.DEPARTMENT, "Physics", true);
		this.chemistry = node(admin(), this.science, ScopeFixtures.DEPARTMENT, "Chemistry", true);
		this.archive = node(admin(), this.science, ScopeFixtures.DEPARTMENT, "Archive", false);
		binder("a physics", this.physics);
		binder("b chemistry", this.chemistry);
		binder("c both", this.physics, this.chemistry);
		binder("d organization");
		// Only someone with a role at the Archive may put something there: the administrator gives themselves one.
		String keeper = createRole("Keeper", ScopeFixtures.CREATE, ScopeFixtures.VIEW);
		assign(admin(), ADMIN, keeper, this.archive).andExpect(status().isCreated());
		binder("e archive", this.archive);
		this.reader = createRole("Reader", ScopeFixtures.VIEW);
	}

	@Test
	@DisplayName("a head sees their department and nothing beside it, in lists, totals and single records alike")
	void departmentAuthority() throws Exception {
		assign(admin(), ALICE, this.reader, this.physics).andExpect(status().isCreated());

		assertSees(user(ALICE), "a physics", "c both");
		put(user(ALICE), "/api/v1/binders/" + this.binders.get("a physics"), "{}").andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("a role at the faculty reaches its departments, but not the one that does not inherit from above")
	void inheritanceAndBoundary() throws Exception {
		assign(admin(), ALICE, this.reader, this.science).andExpect(status().isCreated());
		assertSees(user(ALICE), "a physics", "b chemistry", "c both");

		// A role for the whole organization is cut off there too.
		String everywhere = createRole("Reads everything", ScopeFixtures.VIEW);
		setRoles(BOB, builtInRoleId("USER"), everywhere);
		assertSees(user(BOB), "a physics", "b chemistry", "c both", "d organization");

		assign(admin(), BOB, this.reader, this.archive).andExpect(status().isCreated());
		assertSees(user(BOB), "a physics", "b chemistry", "c both", "d organization", "e archive");
	}

	@Test
	@DisplayName("a deny at a department takes the records there away, also those that lie elsewhere as well")
	void denyAtANode() throws Exception {
		String blocked = read(post(admin(), "/api/v1/roles", "{\"name\":\"Not in physics\",\"description\":\"\",\"grants\":"
				+ "[{\"action\":\"" + ScopeFixtures.VIEW + "\",\"reach\":\"all\",\"effect\":\"DENY\"}]}")
			.andExpect(status().isCreated()), "$.id");
		setRoles(ALICE, builtInRoleId("USER"), createRole("Reads everything", ScopeFixtures.VIEW));
		assign(admin(), ALICE, blocked, this.physics).andExpect(status().isCreated());

		assertSees(user(ALICE), "b chemistry", "d organization");
	}

	@Test
	@DisplayName("a period and a suspension apply on the next request, with nothing running in between")
	void validity() throws Exception {
		Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS);
		String id = read(post(admin(), "/api/v1/users/" + ALICE + "/assignments", "{\"roleId\":\"" + this.reader
				+ "\",\"scopeId\":\"" + this.physics + "\",\"validFrom\":\"" + tomorrow + "\"}")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.active").value(false)), "$.id");
		get(user(ALICE), "/api/v1/binders").andExpect(status().isForbidden());

		change(id, "null", "null", false).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
		assertSees(user(ALICE), "a physics", "c both");

		change(id, "null", "null", true).andExpect(status().isOk());
		get(user(ALICE), "/api/v1/binders").andExpect(status().isForbidden());

		change(id, "null", "\"" + tomorrow + "\"", false).andExpect(status().isOk());
		assertSees(user(ALICE), "a physics", "c both");
		// The end passes.
		this.jdbc.update("update role_assignment set valid_until = utc_timestamp(6) - interval 1 minute where id = unhex(?)",
				id.replace("-", ""));
		get(user(ALICE), "/api/v1/binders").andExpect(status().isForbidden());
		get(user(ALICE), "/api/v1/binders/" + this.binders.get("a physics")).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("an administrator of a department manages it and nothing outside it")
	void scopedAdministrator() throws Exception {
		assign(admin(), BOB, builtInRoleId("ADMIN"), this.physics).andExpect(status().isCreated());

		assign(user(BOB), ALICE, this.reader, this.physics).andExpect(status().isCreated());
		assign(user(BOB), ALICE, this.reader, this.chemistry).andExpect(status().isForbidden());
		assign(user(BOB), ALICE, this.reader, this.science).andExpect(status().isForbidden());
		assign(user(BOB), ALICE, this.reader, null).andExpect(status().isForbidden());
		node(user(BOB), this.physics, ScopeFixtures.DEPARTMENT, "Optics", true);
		post(user(BOB), "/api/v1/scopes", scope(this.chemistry, ScopeFixtures.DEPARTMENT, "Nope", true))
			.andExpect(status().isForbidden());
		// Nothing for the whole organization follows from a role at one department.
		get(user(BOB), "/api/v1/roles").andExpect(status().isForbidden());
		put(user(BOB), "/api/v1/users/" + ALICE + "/roles", "{\"roleIds\":[]}").andExpect(status().isForbidden());
		// The organization's administrator is out of their reach, there as anywhere.
		assign(user(BOB), ADMIN, this.reader, this.physics).andExpect(status().isForbidden());
		assign(user(BOB), BOB, builtInRoleId("ADMIN"), this.science).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("someone with a role to assign roles at a node gives only what they hold there")
	void onlyWhatYouHold() throws Exception {
		String assigner = createRole("Assigner", "access.roles.assign", ScopeFixtures.VIEW);
		assign(admin(), BOB, assigner, this.physics).andExpect(status().isCreated());

		assign(user(BOB), ALICE, this.reader, this.physics).andExpect(status().isCreated());
		String editor = createRole("Editor", ScopeFixtures.VIEW, ScopeFixtures.EDIT);
		assign(user(BOB), ALICE, editor, this.physics).andExpect(status().isForbidden());
		assign(user(BOB), ALICE, this.reader, this.chemistry).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("a role held higher up is not handed on where it does not reach: cut off, or a kind that stops short")
	void nothingBeyondOnesOwnReach() throws Exception {
		String assigner = createRole("Assigner", "access.roles.assign", ScopeFixtures.VIEW);
		setRoles(BOB, builtInRoleId("USER"), assigner);
		assign(user(BOB), ALICE, this.reader, this.physics).andExpect(status().isCreated());
		assign(user(BOB), ALICE, this.reader, this.archive).andExpect(status().isForbidden());
		assign(user(BOB), BOB, this.reader, this.archive).andExpect(status().isForbidden());

		String division = node(admin(), null, ScopeFixtures.PROJECT, "Division", true);
		String batch = node(admin(), division, ScopeFixtures.PROJECT, "Batch", true);
		signIn(CAROL);
		assign(admin(), CAROL, assigner, division).andExpect(status().isCreated());
		assign(user(CAROL), ALICE, this.reader, division).andExpect(status().isCreated());
		assign(user(CAROL), ALICE, this.reader, batch).andExpect(status().isForbidden());
		assign(user(CAROL), CAROL, this.reader, batch).andExpect(status().isForbidden());
		// An administrator of the place may: they could give themselves anything there.
		assign(admin(), BOB, builtInRoleId("ADMIN"), division).andExpect(status().isCreated());
		assign(user(BOB), ALICE, this.reader, batch).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("moving a department moves who reaches it, and the ancestor table matches the parent links")
	void movingAndTheAncestorTable() throws Exception {
		assign(admin(), ALICE, this.reader, this.science).andExpect(status().isCreated());
		String humanities = node(admin(), null, ScopeFixtures.FACULTY, "Humanities", true);
		String version = read(get(admin(), "/api/v1/scopes/" + this.chemistry), "$.version");

		put(admin(), "/api/v1/scopes/" + this.chemistry, "{\"version\":" + version + ",\"name\":\"Chemistry\",\"parentId\":\""
				+ humanities + "\",\"inheritsFromAbove\":true}").andExpect(status().isOk());

		assertSees(user(ALICE), "a physics", "c both");
		assertAncestorsMatchParents();
		// A department cannot go below itself.
		String nested = node(admin(), this.physics, ScopeFixtures.DEPARTMENT, "Optics", true);
		String physicsVersion = read(get(admin(), "/api/v1/scopes/" + this.physics), "$.version");
		put(admin(), "/api/v1/scopes/" + this.physics, "{\"version\":" + physicsVersion + ",\"name\":\"Physics\",\"parentId\":\""
				+ nested + "\",\"inheritsFromAbove\":true}").andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("a place with roles or places below it is not deleted")
	void deleting() throws Exception {
		delete(admin(), "/api/v1/scopes/" + this.science).andExpect(status().isConflict());
		delete(admin(), "/api/v1/scopes/" + this.archive).andExpect(status().isConflict());
		delete(admin(), "/api/v1/scopes/" + this.chemistry).andExpect(status().isNoContent());
		post(admin(), "/api/v1/binders", "{\"title\":\"late\",\"scopeIds\":[\"" + this.chemistry + "\"]}")
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("the explanation names the role and the place, and says why a role does not count")
	void explanation() throws Exception {
		assign(admin(), ALICE, this.reader, this.science).andExpect(status().isCreated());
		String why = "/api/v1/users/" + ALICE + "/access?action=" + ScopeFixtures.VIEW + "&scopeId=";

		get(admin(), why + this.physics).andExpect(status().isOk())
			.andExpect(jsonPath("$.sources.length()").value(1))
			.andExpect(jsonPath("$.sources[0].roleName").value("Reader"))
			.andExpect(jsonPath("$.sources[0].scopeId").value(this.science))
			.andExpect(jsonPath("$.sources[0].status").value("APPLIES"));
		get(admin(), why + this.archive).andExpect(jsonPath("$.sources[0].status").value("DOES_NOT_REACH"));
		get(user(ALICE), why + this.physics).andExpect(status().isForbidden());

		// Someone who views roles at one department is not told about roles held elsewhere.
		assign(admin(), BOB, builtInRoleId("ADMIN"), this.physics).andExpect(status().isCreated());
		assign(admin(), ALICE, createRole("Chemist", ScopeFixtures.VIEW), this.chemistry)
			.andExpect(status().isCreated());
		get(user(BOB), why + this.physics).andExpect(status().isOk())
			.andExpect(jsonPath("$.sources.length()").value(1))
			.andExpect(jsonPath("$.sources[0].roleName").value("Reader"));
		get(user(BOB), why + this.chemistry).andExpect(status().isForbidden());
		get(admin(), "/api/v1/users/" + ALICE + "/access?action=binders.nothing")
			.andExpect(status().isBadRequest());
	}

	// ---------------------------------------------------------------------------------------------------------------

	/** The list holds exactly these titles, and every other binder answers as if it did not exist. */
	private void assertSees(RequestPostProcessor who, String... titles) throws Exception {
		String listing = get(who, "/api/v1/binders").andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(JsonPath.<List<String>>read(listing, "$.titles")).containsExactly(titles);
		assertThat(JsonPath.<Integer>read(listing, "$.total")).isEqualTo(titles.length);
		List<String> visible = List.of(titles);
		for (Map.Entry<String, String> binder : this.binders.entrySet()) {
			get(who, "/api/v1/binders/" + binder.getValue())
				.andExpect(visible.contains(binder.getKey()) ? status().isOk() : status().isNotFound());
		}
	}

	private void assertAncestorsMatchParents() {
		Integer differences = this.jdbc.queryForObject("""
				with recursive up (descendant, ancestor, depth, sealed) as (
				    select id, id, 0, 0 from scope_node
				    union all
				    select up.descendant, n.parent_id, up.depth + 1,
				           if(up.sealed = 1 or n.inherits_from_above = false, 1, 0)
				    from up join scope_node n on n.id = up.ancestor where n.parent_id is not null
				)
				select (select count(*) from up) - (select count(*) from up join scope_node_ancestor a
				        on a.descendant = up.descendant and a.ancestor = up.ancestor and a.depth = up.depth
				        and a.sealed = up.sealed)
				     + (select count(*) from scope_node_ancestor) - (select count(*) from up)
				""", Integer.class);
		assertThat(differences).isZero();
	}

	private void binder(String title, String... scopes) throws Exception {
		String ids = scopes.length == 0 ? "" : "\"" + String.join("\",\"", scopes) + "\"";
		String id = post(admin(), "/api/v1/binders", "{\"title\":\"" + title + "\",\"scopeIds\":[" + ids + "]}")
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		this.binders.put(title, id.replace("\"", ""));
	}

	private String node(RequestPostProcessor who, String parent, String type, String name, boolean inherits)
			throws Exception {
		return read(post(who, "/api/v1/scopes", scope(parent, type, name, inherits)).andExpect(status().isCreated()),
				"$.id");
	}

	private static String scope(String parent, String type, String name, boolean inherits) {
		return "{" + (parent == null ? "" : "\"parentId\":\"" + parent + "\",") + "\"type\":\"" + type + "\",\"name\":\""
				+ name + "\",\"inheritsFromAbove\":" + inherits + "}";
	}

	private org.springframework.test.web.servlet.ResultActions assign(RequestPostProcessor who, UUID user, String role,
			String scope) throws Exception {
		return post(who, "/api/v1/users/" + user + "/assignments",
				"{\"roleId\":\"" + role + "\"" + (scope == null ? "" : ",\"scopeId\":\"" + scope + "\"") + "}");
	}

	private org.springframework.test.web.servlet.ResultActions change(String assignment, String from, String until,
			boolean suspended) throws Exception {
		return put(admin(), "/api/v1/assignments/" + assignment,
				"{\"validFrom\":" + from + ",\"validUntil\":" + until + ",\"suspended\":" + suspended + "}");
	}

}
