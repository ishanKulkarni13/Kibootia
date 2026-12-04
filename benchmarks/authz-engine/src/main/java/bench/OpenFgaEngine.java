package bench;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import tools.jackson.databind.JsonNode;

/**
 * OpenFGA: the facts are copied into it as relationship tuples, one store per tenant, and it is asked. The department tree
 * is there twice: {@code parent} passes headship down and is left out where a department does not inherit, {@code above}
 * passes denials down and is complete. Expiry and the amount limit are conditions on the tuples, so the caller has to
 * send the time, and for an approval the document's amount, with every question.
 */
final class OpenFgaEngine implements Engine {

	private static final String MODEL = """
			{"schema_version":"1.1","type_definitions":[
			 {"type":"user","relations":{"manager":{"this":{}}},
			  "metadata":{"relations":{"manager":{"directly_related_user_types":[{"type":"user"}]}}}},
			 {"type":"dept","relations":{
			   "parent":{"this":{}},"above":{"this":{}},
			   "head":{"union":{"child":[{"this":{}},{"tupleToUserset":{"tupleset":{"relation":"parent"},"computedUserset":{"relation":"head"}}}]}},
			   "approver":{"union":{"child":[{"this":{}},{"tupleToUserset":{"tupleset":{"relation":"parent"},"computedUserset":{"relation":"approver"}}}]}},
			   "denied":{"union":{"child":[{"this":{}},{"tupleToUserset":{"tupleset":{"relation":"above"},"computedUserset":{"relation":"denied"}}}]}}},
			  "metadata":{"relations":{
			   "parent":{"directly_related_user_types":[{"type":"dept"}]},
			   "above":{"directly_related_user_types":[{"type":"dept"}]},
			   "head":{"directly_related_user_types":[{"type":"user","condition":"valid"}]},
			   "approver":{"directly_related_user_types":[{"type":"user","condition":"within_limit"}]},
			   "denied":{"directly_related_user_types":[{"type":"user"}]}}}},
			 {"type":"doc","relations":{
			   "dept":{"this":{}},"author":{"this":{}},"reviewer":{"this":{}},
			   "denied":{"tupleToUserset":{"tupleset":{"relation":"dept"},"computedUserset":{"relation":"denied"}}},
			   "view":{"difference":{"base":{"union":{"child":[
			       {"computedUserset":{"relation":"author"}},{"computedUserset":{"relation":"reviewer"}},
			       {"tupleToUserset":{"tupleset":{"relation":"author"},"computedUserset":{"relation":"manager"}}},
			       {"tupleToUserset":{"tupleset":{"relation":"dept"},"computedUserset":{"relation":"head"}}}]}},
			     "subtract":{"computedUserset":{"relation":"denied"}}}},
			   "reject":{"difference":{"base":{"computedUserset":{"relation":"reviewer"}},"subtract":{"computedUserset":{"relation":"denied"}}}},
			   "approve_as_manager":{"difference":{"base":{"tupleToUserset":{"tupleset":{"relation":"author"},"computedUserset":{"relation":"manager"}}},"subtract":{"computedUserset":{"relation":"denied"}}}},
			   "approve":{"difference":{"base":{"tupleToUserset":{"tupleset":{"relation":"dept"},"computedUserset":{"relation":"approver"}}},"subtract":{"computedUserset":{"relation":"denied"}}}}},
			  "metadata":{"relations":{
			   "dept":{"directly_related_user_types":[{"type":"dept"}]},
			   "author":{"directly_related_user_types":[{"type":"user"}]},
			   "reviewer":{"directly_related_user_types":[{"type":"user"}]}}}}],
			 "conditions":{
			  "valid":{"name":"valid","expression":"current_time < until",
			   "parameters":{"current_time":{"type_name":"TYPE_NAME_TIMESTAMP"},"until":{"type_name":"TYPE_NAME_TIMESTAMP"}}},
			  "within_limit":{"name":"within_limit","expression":"current_time < until && amount <= max_amount",
			   "parameters":{"current_time":{"type_name":"TYPE_NAME_TIMESTAMP"},"until":{"type_name":"TYPE_NAME_TIMESTAMP"},
			    "amount":{"type_name":"TYPE_NAME_INT"},"max_amount":{"type_name":"TYPE_NAME_INT"}}}}}
			""";

	private final Http http;

	private final Model model;

	private final List<String> stores = new ArrayList<>();

	private final List<Map<UUID, java.time.Instant>> created = new ArrayList<>();

	private long start;

	long tuples;

	OpenFgaEngine(Http http, Model model) {
		this.http = http;
		this.model = model;
	}

	void load() throws Exception {
		try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
			for (int t = 0; t < this.model.tenants.size(); t++) {
				Model.Tenant tenant = this.model.tenants.get(t);
				String store = this.http.post("/stores", Map.of("name", "tenant-" + t)).get("id").asString();
				this.http.post("/stores/" + store + "/authorization-models", Http.JSON.readTree(MODEL));
				this.stores.add(store);
				Map<UUID, java.time.Instant> times = new HashMap<>();
				tenant.docs.forEach((doc) -> times.put(doc.id(), doc.createdAt()));
				this.created.add(times);
				List<Future<?>> writes = new ArrayList<>();
				List<Map<String, Object>> tuples = tuples(tenant);
				this.tuples += tuples.size();
				for (int from = 0; from < tuples.size(); from += 100) {
					List<Map<String, Object>> chunk = tuples.subList(from, Math.min(from + 100, tuples.size()));
					writes.add(pool.submit(() -> this.http.post("/stores/" + store + "/write",
							Map.of("writes", Map.of("tuple_keys", chunk)))));
				}
				for (Future<?> write : writes) {
					write.get();
				}
			}
		}
		this.start = this.http.requests.get();
	}

	private static Map<String, Object> tuple(String user, String relation, String object) {
		return Map.of("user", user, "relation", relation, "object", object);
	}

	private List<Map<String, Object>> tuples(Model.Tenant tenant) {
		List<Map<String, Object>> tuples = new ArrayList<>();
		for (int d = 0; d < tenant.depts.size(); d++) {
			Model.Dept dept = tenant.depts.get(d);
			if (dept.parent() >= 0) {
				String parent = "dept:" + tenant.depts.get(dept.parent()).id();
				tuples.add(tuple(parent, "above", "dept:" + dept.id()));
				if (dept.inherits()) {
					tuples.add(tuple(parent, "parent", "dept:" + dept.id()));
				}
			}
		}
		for (int p = 1; p < tenant.people.size(); p++) {
			tuples.add(tuple("user:" + tenant.people.get(tenant.manager[p]), "manager", "user:" + tenant.people.get(p)));
		}
		tenant.heads.forEach((head) -> tuples.addAll(headTuples(tenant, head)));
		for (Model.Denial denial : tenant.denials) {
			tuples.add(tuple("user:" + tenant.people.get(denial.person()), "denied",
					"dept:" + tenant.depts.get(denial.dept()).id()));
		}
		for (Model.Doc doc : tenant.docs) {
			String object = "doc:" + doc.id();
			tuples.add(tuple("user:" + tenant.people.get(doc.author()), "author", object));
			for (int d : doc.depts()) {
				tuples.add(tuple("dept:" + tenant.depts.get(d).id(), "dept", object));
			}
			if (doc.reviewer() >= 0) {
				tuples.add(tuple("user:" + tenant.people.get(doc.reviewer()), "reviewer", object));
			}
		}
		return tuples;
	}

	private static List<Map<String, Object>> headTuples(Model.Tenant tenant, Model.Head head) {
		String user = "user:" + tenant.people.get(head.person());
		String dept = "dept:" + tenant.depts.get(head.dept()).id();
		String until = head.until().toString();
		return List.of(
				Map.of("user", user, "relation", "head", "object", dept, "condition",
						Map.of("name", "valid", "context", Map.of("until", until))),
				Map.of("user", user, "relation", "approver", "object", dept, "condition",
						Map.of("name", "within_limit", "context", Map.of("until", until, "max_amount", head.limit()))));
	}

	@Override
	public String name() {
		return "OpenFGA";
	}

	@Override
	public long roundTrips() {
		return this.http.requests.get() - this.start;
	}

	@Override
	public Model.Answer check(int tenant, int person, String action, Model.Doc doc) throws IOException, InterruptedException {
		String user = "user:" + this.model.tenants.get(tenant).people.get(person);
		Map<String, Object> context = Map.of("current_time", this.model.now.toString(), "amount", doc.amount());
		List<Map<String, Object>> checks = new ArrayList<>();
		for (String relation : action.equals("view") ? List.of("view") : List.of("view", action)) {
			checks.add(Map.of("correlation_id", relation, "context", context, "tuple_key",
					tuple(user, relation, "doc:" + doc.id())));
		}
		JsonNode result = this.http.post("/stores/" + this.stores.get(tenant) + "/batch-check", Map.of("checks", checks))
			.get("result");
		if (!result.get("view").path("allowed").asBoolean(false)) {
			return Model.Answer.HIDDEN;
		}
		return result.get(action).path("allowed").asBoolean(false) ? Model.Answer.ALLOWED : Model.Answer.REFUSED;
	}

	/**
	 * Every identifier comes back in no order, so the page and the total are worked out here. In an application the
	 * identifiers would go back into the database to be sorted and paged; that second step is not timed.
	 */
	@Override
	public Page list(int tenant, int person, String action) throws IOException, InterruptedException {
		if (action.equals("approve")) {
			throw new Unsupported("an amount limit depends on each document's amount, which a list question cannot carry");
		}
		JsonNode objects = this.http.post("/stores/" + this.stores.get(tenant) + "/list-objects",
				Map.of("user", "user:" + this.model.tenants.get(tenant).people.get(person), "relation", action, "type", "doc",
						"context", Map.of("current_time", this.model.now.toString())))
			.get("objects");
		List<UUID> ids = new ArrayList<>();
		objects.forEach((object) -> ids.add(UUID.fromString(object.asString().substring("doc:".length()))));
		Map<UUID, java.time.Instant> times = this.created.get(tenant);
		List<UUID> page = ids.stream()
			.sorted(Comparator.comparing((UUID id) -> times.get(id)).reversed())
			.limit(PAGE)
			.toList();
		return new Page(page, ids.size());
	}

	@Override
	public void revoke(int tenant, Model.Head head) throws IOException, InterruptedException {
		Model.Tenant it = this.model.tenants.get(tenant);
		List<Map<String, Object>> deletes = headTuples(it, head).stream()
			.map((t) -> tuple((String) t.get("user"), (String) t.get("relation"), (String) t.get("object")))
			.toList();
		this.http.post("/stores/" + this.stores.get(tenant) + "/write", Map.of("deletes", Map.of("tuple_keys", deletes)));
	}

	@Override
	public void restore(int tenant, Model.Head head) throws IOException, InterruptedException {
		this.http.post("/stores/" + this.stores.get(tenant) + "/write",
				Map.of("writes", Map.of("tuple_keys", headTuples(this.model.tenants.get(tenant), head))));
	}

}
