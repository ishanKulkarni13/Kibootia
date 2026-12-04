package bench;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

/**
 * Cerbos: it holds the rules and no data. For a check the application reads what the rules need (here from MySQL) and
 * sends it along; for a list Cerbos returns a condition, which the application has to turn into SQL itself. That
 * translator is part of what is measured, and part of what an application would have to maintain.
 */
final class CerbosEngine implements Engine {

	private final Http http;

	private final Database db;

	private final Model model;

	private final SqlEngine writer;

	private final long statementsAtStart;

	CerbosEngine(Http http, Database db, Model model, SqlEngine writer) {
		this.http = http;
		this.db = db;
		this.model = model;
		this.writer = writer;
		this.statementsAtStart = db.statements.get();
	}

	@Override
	public String name() {
		return "Cerbos with MySQL";
	}

	@Override
	public long roundTrips() {
		return this.http.requests.get() + this.db.statements.get() - this.statementsAtStart;
	}

	private record Value(String kind, UUID id, int number) {
	}

	private Map<String, Object> principal(UUID tenant, UUID me) throws SQLException {
		List<Value> values = this.db.query(
				"select 'head', dept, amount_limit from assignment where tenant = ? and person = ? and valid_until > ?"
						+ " union all select 'denied', dept, 0 from denial where tenant = ? and person = ?",
				List.of(tenant, me, this.model.now, tenant, me),
				(rows) -> new Value(rows.getString(1), this.db.uuid(rows, 2), rows.getInt(3)));
		List<String> heads = new ArrayList<>();
		List<String> denied = new ArrayList<>();
		int limit = 0;
		for (Value value : values) {
			if (value.kind().equals("head")) {
				heads.add(value.id().toString());
				limit = Math.max(limit, value.number());
			}
			else {
				denied.add(value.id().toString());
			}
		}
		return Map.of("id", me.toString(), "roles", List.of("user"), "attr",
				Map.of("headDepts", heads, "deniedDepts", denied, "limit", limit));
	}

	/** What the rules ask of a document, or null when this tenant has no such document. */
	private Map<String, Object> attributes(UUID tenant, UUID doc) throws SQLException {
		List<Value> values = this.db.query(
				"select 'author', author, amount from doc where tenant = ? and id = ?"
						+ " union all select 'manager', p.manager, 0 from doc d join person p on p.tenant = d.tenant and p.id = d.author"
						+ " where d.tenant = ? and d.id = ?"
						+ " union all select 'reviewer', person, 0 from doc_reviewer where tenant = ? and doc = ?"
						+ " union all select 'scope', dept, 0 from doc_scope where tenant = ? and doc = ?"
						+ " union all select 'all', c.ancestor, 0 from doc_dept dd join dept_closure c on c.tenant = dd.tenant"
						+ " and c.descendant = dd.dept where dd.tenant = ? and dd.doc = ?",
				List.of(tenant, doc, tenant, doc, tenant, doc, tenant, doc, tenant, doc),
				(rows) -> new Value(rows.getString(1), this.db.uuid(rows, 2), rows.getInt(3)));
		Map<String, Object> attributes = new HashMap<>();
		List<String> reviewers = new ArrayList<>();
		List<String> scopes = new ArrayList<>();
		List<String> all = new ArrayList<>();
		attributes.put("authorManager", "");
		for (Value value : values) {
			String id = value.id() == null ? "" : value.id().toString();
			switch (value.kind()) {
				case "author" -> {
					attributes.put("author", id);
					attributes.put("amount", value.number());
				}
				case "manager" -> attributes.put("authorManager", id);
				case "reviewer" -> reviewers.add(id);
				case "scope" -> scopes.add(id);
				default -> all.add(id);
			}
		}
		if (!attributes.containsKey("author")) {
			return null;
		}
		attributes.put("reviewers", reviewers);
		attributes.put("scopes", scopes);
		attributes.put("allScopes", all);
		return attributes;
	}

	@Override
	public Model.Answer check(int tenant, int person, String action, Model.Doc doc) throws Exception {
		Model.Tenant it = this.model.tenants.get(tenant);
		Map<String, Object> attributes = attributes(it.id, doc.id());
		if (attributes == null) {
			return Model.Answer.HIDDEN;
		}
		List<String> actions = action.equals("view") ? List.of("view") : List.of("view", action);
		JsonNode answers = this.http
			.post("/api/check/resources",
					Map.of("requestId", "check", "principal", principal(it.id, it.people.get(person)), "resources",
							List.of(Map.of("actions", actions, "resource",
									Map.of("kind", "doc", "id", doc.id().toString(), "attr", attributes)))))
			.get("results")
			.get(0)
			.get("actions");
		if (!"EFFECT_ALLOW".equals(answers.get("view").asString())) {
			return Model.Answer.HIDDEN;
		}
		return "EFFECT_ALLOW".equals(answers.get(action).asString()) ? Model.Answer.ALLOWED : Model.Answer.REFUSED;
	}

	@Override
	public Page list(int tenant, int person, String action) throws SQLException, IOException, InterruptedException {
		Model.Tenant it = this.model.tenants.get(tenant);
		JsonNode filter = this.http
			.post("/api/plan/resources", Map.of("requestId", "plan", "action", action, "principal",
					principal(it.id, it.people.get(person)), "resource", Map.of("kind", "doc")))
			.get("filter");
		String kind = filter.get("kind").asString();
		if (kind.equals("KIND_ALWAYS_DENIED")) {
			return new Page(List.of(), 0);
		}
		List<Object> values = new ArrayList<>();
		values.add(it.id);
		String where = " from doc d where d.tenant = ?";
		if (kind.equals("KIND_CONDITIONAL")) {
			where += " and " + translate(filter.get("condition"), values);
		}
		List<UUID> ids = this.db.query("select d.id" + where + " order by d.created_at desc, d.id desc limit " + PAGE, values,
				(rows) -> this.db.uuid(rows, 1));
		long total = this.db.query("select count(*)" + where, values, (rows) -> rows.getLong(1)).getFirst();
		return new Page(ids, total);
	}

	// --- from Cerbos's condition to SQL -------------------------------------------------------------------------

	private String translate(JsonNode node, List<Object> values) {
		JsonNode expression = node.get("expression");
		if (expression == null) {
			if (node.has("value")) {
				return node.get("value").asBoolean() ? "1 = 1" : "1 = 0";
			}
			throw new Unsupported("the translator does not read this part of a plan: " + node);
		}
		String operator = expression.get("operator").asString();
		JsonNode operands = expression.get("operands");
		return switch (operator) {
			case "and", "or" -> {
				List<String> parts = new ArrayList<>();
				operands.forEach((operand) -> parts.add(translate(operand, values)));
				yield "(" + String.join(" " + operator + " ", parts) + ")";
			}
			case "not" -> "not " + translate(operands.get(0), values);
			case "eq" -> compare(operands, "=", "=", values);
			case "ne" -> compare(operands, "<>", "<>", values);
			case "lt" -> compare(operands, "<", ">", values);
			case "le" -> compare(operands, "<=", ">=", values);
			case "gt" -> compare(operands, ">", "<", values);
			case "ge" -> compare(operands, ">=", "<=", values);
			case "in", "hasIntersection" -> membership(operands, values);
			default -> throw new Unsupported("the translator does not know the operator " + operator);
		};
	}

	/** A comparison of one attribute of the document with one value, written either way round. */
	private String compare(JsonNode operands, String operator, String mirrored, List<Object> values) {
		boolean attributeFirst = operands.get(0).has("variable");
		JsonNode attribute = operands.get(attributeFirst ? 0 : 1);
		JsonNode value = operands.get(attributeFirst ? 1 : 0).get("value");
		String column = switch (name(attribute)) {
			case "author" -> "d.author";
			case "amount" -> "d.amount";
			case "authorManager" -> "(select p.manager from person p where p.tenant = d.tenant and p.id = d.author)";
			default -> throw new Unsupported("no column for " + name(attribute));
		};
		values.add(name(attribute).equals("amount") ? (Object) value.asInt() : UUID.fromString(value.asString()));
		return column + " " + (attributeFirst ? operator : mirrored) + " ?";
	}

	/** "this value is in that list attribute", or "that list attribute shares an element with these values". */
	private String membership(JsonNode operands, List<Object> values) {
		boolean attributeFirst = operands.get(0).has("variable");
		JsonNode attribute = operands.get(attributeFirst ? 0 : 1);
		JsonNode value = operands.get(attributeFirst ? 1 : 0).get("value");
		List<UUID> wanted = new ArrayList<>();
		if (value.isArray()) {
			value.forEach((element) -> wanted.add(UUID.fromString(element.asString())));
		}
		else {
			wanted.add(UUID.fromString(value.asString()));
		}
		if (wanted.isEmpty()) {
			return "1 = 0";
		}
		String marks = String.join(",", wanted.stream().map((id) -> "?").toList());
		String sql = switch (name(attribute)) {
			case "reviewers" -> "exists (select 1 from doc_reviewer r where r.tenant = d.tenant and r.doc = d.id"
					+ " and r.person in (" + marks + "))";
			case "scopes" -> "exists (select 1 from doc_scope s where s.tenant = d.tenant and s.doc = d.id and s.dept in ("
					+ marks + "))";
			case "allScopes" -> "exists (select 1 from doc_dept dd join dept_closure c on c.tenant = dd.tenant"
					+ " and c.descendant = dd.dept where dd.tenant = d.tenant and dd.doc = d.id and c.ancestor in (" + marks
					+ "))";
			case "author" -> "d.author in (" + marks + ")";
			case "authorManager" -> "(select p.manager from person p where p.tenant = d.tenant and p.id = d.author) in ("
					+ marks + ")";
			default -> throw new Unsupported("no column for " + name(attribute));
		};
		values.addAll(wanted);
		return sql;
	}

	private static String name(JsonNode variable) {
		String path = variable.get("variable").asString();
		return path.substring(path.lastIndexOf('.') + 1);
	}

	@Override
	public void revoke(int tenant, Model.Head head) throws Exception {
		this.writer.revoke(tenant, head);
	}

	@Override
	public void restore(int tenant, Model.Head head) throws Exception {
		this.writer.restore(tenant, head);
	}

}
