package com.kibootia.backend.access;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.kibootia.backend.AdminApiTest;
import com.kibootia.backend.platform.authorization.Principal;
import com.kibootia.backend.platform.authorization.ResourceRef;
import com.kibootia.backend.platform.authorization.ResourceRule;
import com.kibootia.backend.platform.persistence.UuidBytes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The reference scenarios milestone 9 has to pass (T1, T3, T8, T10, E2 to E4 and E7), told with binders in places. T1,
 * T8 and E4 are also in {@link ScopesIT}. Nothing here needs a word of the applications the scenarios came from in
 * foundation code.
 */
@Import({ ScopeFixtures.class, ScopeScenariosIT.Submitted.class })
@TestPropertySource(properties = "kibootia.access.scopes-enabled=true")
class ScopeScenariosIT extends AdminApiTest {

	private static final String RELATION_OWNER = "/relation:owner";

	/** A state only the application knows: nobody edits a binder that has been submitted. */
	@TestConfiguration(proxyBeanMethods = false)
	static class Submitted {

		@Bean
		ResourceRule submittedBinders(JdbcTemplate jdbc) {
			return new ResourceRule() {

				@Override
				public String name() {
					return "submitted-binder";
				}

				@Override
				public boolean appliesTo(String resourceType, String action) {
					return ScopeFixtures.BINDER.equals(resourceType) && ScopeFixtures.EDIT.equals(action);
				}

				@Override
				public Optional<String> objection(Principal principal, String action, ResourceRef resource) {
					Integer submitted = jdbc.queryForObject(
							"select count(*) from test_binder where id = ? and title like 'submitted%'", Integer.class,
							(Object) UuidBytes.toBytes(UUID.fromString(String.valueOf(resource.id()))));
					return (submitted != null && submitted > 0) ? Optional.of("submitted") : Optional.empty();
				}

			};
		}

	}

	private String faculty;

	private String physics;

	private String chemistry;

	private final Map<String, String> binders = new LinkedHashMap<>();

	@BeforeEach
	void tree() throws Exception {
		this.jdbc.update("delete from test_binder_scope");
		this.jdbc.update("delete from test_binder");
		this.binders.clear();
		ensureAdmin();
		signIn(ALICE);
		signIn(BOB);
		signIn(CAROL);
		this.faculty = node(null, ScopeFixtures.FACULTY, "Science");
		this.physics = node(this.faculty, ScopeFixtures.DEPARTMENT, "Physics");
		this.chemistry = node(this.faculty, ScopeFixtures.DEPARTMENT, "Chemistry");
	}

	@Test
	@DisplayName("T3: a representative of a division and one of a batch each handle their own kind of record, and assign nobody")
	void representativesByKind() throws Exception {
		// A place whose roles do not pass down: the division's records are the lectures for everyone, a batch's its labs.
		String division = node(null, ScopeFixtures.PROJECT, "Division A");
		String batch = node(division, ScopeFixtures.PROJECT, "Batch A1");
		String otherBatch = node(division, ScopeFixtures.PROJECT, "Batch A2");
		binder(admin(), "theory", division);
		binder(admin(), "lab one", batch);
		binder(admin(), "lab two", otherBatch);
		String representative = createRole("Representative", ScopeFixtures.VIEW, ScopeFixtures.EDIT);
		assign(ALICE, representative, division);
		assign(BOB, representative, batch);

		assertSees(user(ALICE), "theory");
		assertSees(user(BOB), "lab one");
		edit(user(ALICE), "theory").andExpect(status().isOk());
		edit(user(ALICE), "lab one").andExpect(status().isNotFound());
		edit(user(BOB), "lab one").andExpect(status().isOk());
		edit(user(BOB), "lab two").andExpect(status().isNotFound());
		edit(user(BOB), "theory").andExpect(status().isNotFound());
		post(user(ALICE), "/api/v1/users/" + CAROL + "/assignments",
				"{\"roleId\":\"" + representative + "\",\"scopeId\":\"" + division + "\"}")
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("T10: someone given only reading changes and creates nothing")
	void readOnly() throws Exception {
		binder(admin(), "timetable", this.physics);
		assign(ALICE, createRole("Student", ScopeFixtures.VIEW), this.physics);

		assertSees(user(ALICE), "timetable");
		edit(user(ALICE), "timetable").andExpect(status().isForbidden());
		post(user(ALICE), "/api/v1/binders", "{\"title\":\"mine\",\"scopeIds\":[\"" + this.physics + "\"]}")
			.andExpect(status().isForbidden());
		post(user(ALICE), "/api/v1/binders", "{\"title\":\"mine\",\"scopeIds\":[]}").andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("E2: an author edits their own draft, a head the drafts of their department, nobody a submitted one")
	void draftEditing() throws Exception {
		assign(ALICE, createRole("Writer", ScopeFixtures.CREATE), this.physics);
		setRoles(ALICE, builtInRoleId("USER"),
				createRole("Own binders", ScopeFixtures.VIEW + RELATION_OWNER, ScopeFixtures.EDIT + RELATION_OWNER));
		assign(BOB, createRole("Head", ScopeFixtures.VIEW, ScopeFixtures.EDIT), this.physics);
		binder(user(ALICE), "draft by alice", this.physics);
		binder(admin(), "draft by another", this.physics);
		binder(user(ALICE), "submitted by alice", this.physics);

		edit(user(ALICE), "draft by alice").andExpect(status().isOk());
		edit(user(ALICE), "draft by another").andExpect(status().isNotFound());
		edit(user(BOB), "draft by another").andExpect(status().isOk());
		edit(user(ALICE), "submitted by alice").andExpect(status().isForbidden());
		edit(user(BOB), "submitted by alice").andExpect(status().isForbidden());
		edit(admin(), "submitted by alice").andExpect(status().isForbidden());
		assertSees(user(ALICE), "draft by alice", "submitted by alice");
	}

	@Test
	@DisplayName("E3 and E4: pages, totals and a filter's choices hold what is in scope, and a record in two places once")
	void scopedLists() throws Exception {
		assign(ALICE, createRole("Writer", ScopeFixtures.CREATE), this.chemistry);
		binder(user(ALICE), "hidden", this.chemistry);
		binder(admin(), "a", this.physics);
		binder(admin(), "b", this.physics, this.chemistry);
		binder(admin(), "c", this.physics);
		String reader = createRole("Reader", ScopeFixtures.VIEW);
		assign(BOB, reader, this.physics);

		get(user(BOB), "/api/v1/binders?page=0&size=2").andExpect(status().isOk())
			.andExpect((result) -> assertListing(result.getResponse().getContentAsString(), 3, "a", "b"));
		get(user(BOB), "/api/v1/binders?page=1&size=2").andExpect(status().isOk())
			.andExpect((result) -> assertListing(result.getResponse().getContentAsString(), 3, "c"));
		// Alice wrote only the record outside Bob's scope, so she is not offered as a choice.
		get(user(BOB), "/api/v1/binders/writers").andExpect(status().isOk())
			.andExpect((result) -> assertThat(JsonPath.<List<String>>read(result.getResponse().getContentAsString(), "$"))
				.containsExactly(ADMIN.toString()));
		get(user(BOB), "/api/v1/binders/" + this.binders.get("hidden")).andExpect(status().isNotFound());
		get(user(BOB), "/api/v1/binders/" + UUID.randomUUID()).andExpect(status().isNotFound());

		// The same record in two places of one reader is still one record.
		assign(CAROL, reader, this.physics);
		assign(CAROL, reader, this.chemistry);
		get(user(CAROL), "/api/v1/binders")
			.andExpect((result) -> assertListing(result.getResponse().getContentAsString(), 4, "a", "b", "c", "hidden"));
	}

	@Test
	@DisplayName("E7: of two roles, each action reaches as far as the wider one gives it")
	void widestWins() throws Exception {
		binder(admin(), "chemistry", this.chemistry);
		binder(admin(), "physics", this.physics);
		assign(ALICE, createRole("Editor", ScopeFixtures.VIEW, ScopeFixtures.EDIT), this.physics);
		assign(ALICE, createRole("Faculty reader", ScopeFixtures.VIEW), this.faculty);

		assertSees(user(ALICE), "chemistry", "physics");
		edit(user(ALICE), "physics").andExpect(status().isOk());
		edit(user(ALICE), "chemistry").andExpect(status().isForbidden());
	}

	// ---------------------------------------------------------------------------------------------------------------

	private static void assertListing(String json, int total, String... titles) {
		assertThat(JsonPath.<Integer>read(json, "$.total")).isEqualTo(total);
		assertThat(JsonPath.<List<String>>read(json, "$.titles")).containsExactly(titles);
	}

	private void assertSees(RequestPostProcessor who, String... titles) throws Exception {
		String listing = get(who, "/api/v1/binders").andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertListing(listing, titles.length, titles);
	}

	private ResultActions edit(RequestPostProcessor who, String title) throws Exception {
		return put(who, "/api/v1/binders/" + this.binders.get(title), "{}");
	}

	private void binder(RequestPostProcessor who, String title, String... places) throws Exception {
		String ids = "\"" + String.join("\",\"", places) + "\"";
		String id = post(who, "/api/v1/binders", "{\"title\":\"" + title + "\",\"scopeIds\":[" + ids + "]}")
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		this.binders.put(title, id.replace("\"", ""));
	}

	private String node(String parent, String type, String name) throws Exception {
		String body = "{" + (parent == null ? "" : "\"parentId\":\"" + parent + "\",") + "\"type\":\"" + type
				+ "\",\"name\":\"" + name + "\",\"inheritsFromAbove\":true}";
		return read(post(admin(), "/api/v1/scopes", body).andExpect(status().isCreated()), "$.id");
	}

	private void assign(UUID user, String role, String place) throws Exception {
		post(admin(), "/api/v1/users/" + user + "/assignments",
				"{\"roleId\":\"" + role + "\",\"scopeId\":\"" + place + "\"}")
			.andExpect(status().isCreated());
	}

}
