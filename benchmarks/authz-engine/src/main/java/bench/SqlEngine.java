package bench;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Kibootia's way: the rules written as conditions in the application's own queries. Three shapes of the list are
 * measured, because which one a database runs well is the thing to find out:
 *
 * <ul>
 * <li>{@code exists}: walk the documents newest first and test each one;</li>
 * <li>{@code candidates}: gather the identifiers the person could see, then sort them;</li>
 * <li>{@code precomputed}: as exists, with the departments of a document and their ancestors kept in a table.</li>
 * <li>{@code adaptive}: the total is added up from that table; the page is taken by walking newest first when the person
 * sees many documents and from the candidates when they see few.</li>
 * </ul>
 *
 * A check is one statement in every shape.
 */
final class SqlEngine implements Engine {

	enum Shape {
		EXISTS, CANDIDATES, PRECOMPUTED, ADAPTIVE
	}

	private final Database db;

	private final Model model;

	private final Shape shape;

	/** PostgreSQL row-level security: each question is a transaction that first says which tenant it is for. */
	private final boolean rowSecurity;

	private final String name;

	private final long start;

	SqlEngine(Database db, Model model, Shape shape, boolean rowSecurity, String name) {
		this.db = db;
		this.model = model;
		this.shape = shape;
		this.rowSecurity = rowSecurity;
		this.name = name;
		this.start = db.statements.get();
	}

	@Override
	public String name() {
		return this.name;
	}

	@Override
	public long roundTrips() {
		return this.db.statements.get() - this.start;
	}

	/** A condition and the values of its question marks, kept together so that they cannot get out of step. */
	private static final class Sql {

		final StringBuilder text = new StringBuilder();

		final List<Object> values = new ArrayList<>();

		Sql add(String part, Object... bound) {
			this.text.append(part);
			this.values.addAll(List.of(bound));
			return this;
		}

		Sql add(Sql other) {
			this.text.append(other.text);
			this.values.addAll(other.values);
			return this;
		}

	}

	/** The person heads a department the document {@code d} is in, directly or from above. */
	private Sql heads(UUID me, boolean withinLimit) {
		String limit = withinLimit ? " and d.amount <= a.amount_limit" : "";
		if (this.shape == Shape.PRECOMPUTED || this.shape == Shape.ADAPTIVE) {
			return new Sql().add("exists (select 1 from assignment a join doc_scope s on s.tenant = a.tenant and s.dept = a.dept"
					+ " where a.tenant = d.tenant and a.person = ? and a.valid_until > ? and s.doc = d.id" + limit + ")", me,
					this.model.now);
		}
		return new Sql().add("exists (select 1 from doc_dept dd join dept_closure c on c.tenant = dd.tenant"
				+ " and c.descendant = dd.dept and c.blocked = false join assignment a on a.tenant = c.tenant"
				+ " and a.dept = c.ancestor where dd.tenant = d.tenant and dd.doc = d.id and a.person = ?"
				+ " and a.valid_until > ?" + limit + ")", me, this.model.now);
	}

	private static Sql reviews(UUID me) {
		return new Sql().add("exists (select 1 from doc_reviewer r where r.tenant = d.tenant and r.doc = d.id"
				+ " and r.person = ?)", me);
	}

	private static Sql manages(UUID me) {
		return new Sql().add("exists (select 1 from person p where p.tenant = d.tenant and p.id = d.author"
				+ " and p.manager = ?)", me);
	}

	private static Sql notDenied(UUID me) {
		return new Sql().add("not exists (select 1 from denial x join dept_closure c on c.tenant = x.tenant"
				+ " and c.ancestor = x.dept join doc_dept dd on dd.tenant = c.tenant and dd.dept = c.descendant"
				+ " where x.tenant = d.tenant and x.person = ? and dd.doc = d.id)", me);
	}

	/** Whether the person may do the action on the document {@code d}. */
	private Sql condition(String action, UUID me) {
		Sql rule = switch (action) {
			case "view" -> new Sql().add("(d.author = ? or ", me)
				.add(reviews(me))
				.add(" or ")
				.add(manages(me))
				.add(" or ")
				.add(heads(me, false))
				.add(")");
			case "reject" -> reviews(me);
			case "approve_as_manager" -> manages(me);
			case "approve" -> heads(me, true);
			default -> throw new IllegalArgumentException(action);
		};
		return rule.add(" and ").add(notDenied(me));
	}

	@Override
	public Model.Answer check(int tenant, int person, String action, Model.Doc doc) throws SQLException {
		Model.Tenant it = this.model.tenants.get(tenant);
		UUID me = it.people.get(person);
		Sql sql = new Sql().add("select case when ")
			.add(condition("view", me))
			.add(" then 1 else 0 end, case when ")
			.add(condition(action, me))
			.add(" then 1 else 0 end from doc d where d.tenant = ? and d.id = ?", it.id, doc.id());
		return inTenant(it.id, () -> this.db
			.query(sql.text.toString(), sql.values, (rows) -> rows.getInt(1) == 0 ? Model.Answer.HIDDEN
					: rows.getInt(2) == 1 ? Model.Answer.ALLOWED : Model.Answer.REFUSED)
			.stream()
			.findFirst()
			.orElse(Model.Answer.HIDDEN));
	}

	@Override
	public Page list(int tenant, int person, String action) throws SQLException {
		Model.Tenant it = this.model.tenants.get(tenant);
		UUID me = it.people.get(person);
		if (this.shape == Shape.ADAPTIVE) {
			return inTenant(it.id, () -> adaptive(it.id, me, action));
		}
		Sql with = new Sql();
		Sql from = new Sql();
		if (this.shape == Shape.CANDIDATES) {
			// Every way a document can reach the person; the rule itself then decides.
			with.add("with ids as (select dd.doc as id from assignment a join dept_closure c on c.tenant = a.tenant"
					+ " and c.ancestor = a.dept and c.blocked = false join doc_dept dd on dd.tenant = c.tenant"
					+ " and dd.dept = c.descendant where a.tenant = ? and a.person = ? and a.valid_until > ?"
					+ " union select id from doc where tenant = ? and author = ?"
					+ " union select doc from doc_reviewer where tenant = ? and person = ?"
					+ " union select w.id from person p join doc w on w.tenant = p.tenant and w.author = p.id"
					+ " where p.tenant = ? and p.manager = ?) ", it.id, me, this.model.now, it.id, me, it.id, me, it.id, me);
			from.add(" from ids join doc d on d.tenant = ? and d.id = ids.id where ", it.id).add(condition(action, me));
		}
		else {
			from.add(" from doc d where d.tenant = ? and ", it.id).add(condition(action, me));
		}
		Sql page = new Sql().add(with).add("select d.id").add(from).add(" order by d.created_at desc, d.id desc limit " + PAGE);
		Sql count = new Sql().add(with).add("select count(*)").add(from);
		return inTenant(it.id, () -> new Page(
				this.db.query(page.text.toString(), page.values, (rows) -> this.db.uuid(rows, 1)),
				this.db.query(count.text.toString(), count.values, (rows) -> rows.getLong(1)).getFirst()));
	}

	/** A person who sees more documents than this gets the page by walking newest first. */
	private static final long MANY = 2000;

	/** One department the person heads now, and up to which amount. */
	private record Headed(UUID dept, int limit) {
	}

	/**
	 * The total is the documents under the headed departments (read from the precomputed table), plus the documents
	 * reached by a relation that are not among those, minus what a denial takes away.
	 */
	private Page adaptive(UUID tenant, UUID me, String action) throws SQLException {
		boolean byHeadship = action.equals("view") || action.equals("approve");
		boolean limited = action.equals("approve");
		List<Headed> headed = byHeadship ? this.db.query(
				"select dept, amount_limit from assignment where tenant = ? and person = ? and valid_until > ?",
				List.of(tenant, me, this.model.now), (rows) -> new Headed(this.db.uuid(rows, 1), rows.getInt(2)))
				: List.of();
		Sql related = related(action, tenant, me);

		long inScope = 0;
		if (headed.size() == 1) {
			inScope = count(new Sql().add("select count(*) from (").add(scopeIds(tenant, headed.get(0), limited))
				.add(") s"));
		}
		else if (!headed.isEmpty()) {
			inScope = count(new Sql().add("select count(*) from (").add(scopeUnion(tenant, headed, limited)).add(") s"));
		}
		long outside = 0;
		if (related != null) {
			Sql sql = new Sql().add("select count(*) from (").add(related).add(") r");
			if (!headed.isEmpty()) {
				sql.add(" where not ").add(underHeadship(tenant, "r.id", headed, limited));
			}
			outside = count(sql);
		}
		long denied = 0;
		long denials = count(new Sql().add("select count(*) from denial where tenant = ? and person = ?", tenant, me));
		if (denials > 0 && (related != null || !headed.isEmpty())) {
			Sql sql = new Sql()
				.add("select count(*) from (select distinct dd.doc as id from denial x join dept_closure c on c.tenant ="
						+ " x.tenant and c.ancestor = x.dept join doc_dept dd on dd.tenant = c.tenant and dd.dept ="
						+ " c.descendant where x.tenant = ? and x.person = ?) x where ", tenant, me)
				.add("(");
			if (!headed.isEmpty()) {
				sql.add(underHeadship(tenant, "x.id", headed, limited));
			}
			if (related != null) {
				sql.add(headed.isEmpty() ? "" : " or ")
					.add("exists (select 1 from doc d where d.tenant = ? and d.id = x.id and ", tenant)
					.add(relation(action, me))
					.add(")");
			}
			sql.add(")");
			denied = count(sql);
		}
		long total = inScope + outside - denied;
		if (total == 0) {
			return new Page(List.of(), 0);
		}

		Sql page = new Sql();
		if (total > MANY) {
			page.add("select d.id from doc d " + (this.db.postgres ? "" : "force index (doc_newest) ")
					+ "where d.tenant = ? and ", tenant).add(condition(action, me));
		}
		else {
			Sql ids = new Sql();
			if (!headed.isEmpty()) {
				ids.add(scopeUnion(tenant, headed, limited));
			}
			if (related != null) {
				ids.add(headed.isEmpty() ? "" : " union ").add(related);
			}
			page.add("with ids as (").add(ids).add(") select d.id from ids join doc d on d.tenant = ? and d.id = ids.id"
					+ " where ", tenant).add(condition(action, me));
		}
		page.add(" order by d.created_at desc, d.id desc limit " + PAGE);
		return new Page(this.db.query(page.text.toString(), page.values, (rows) -> this.db.uuid(rows, 1)), total);
	}

	private long count(Sql sql) throws SQLException {
		return this.db.query(sql.text.toString(), sql.values, (rows) -> rows.getLong(1)).getFirst();
	}

	private static Sql scopeIds(UUID tenant, Headed headed, boolean limited) {
		Sql sql = new Sql().add("select doc as id from doc_scope where tenant = ? and dept = ?", tenant, headed.dept());
		return limited ? sql.add(" and amount <= ?", headed.limit()) : sql;
	}

	private static Sql scopeUnion(UUID tenant, List<Headed> headed, boolean limited) {
		Sql sql = new Sql();
		for (int i = 0; i < headed.size(); i++) {
			sql.add(i == 0 ? "" : " union ").add(scopeIds(tenant, headed.get(i), limited));
		}
		return sql;
	}

	private static Sql underHeadship(UUID tenant, String doc, List<Headed> headed, boolean limited) {
		Sql sql = new Sql().add("exists (select 1 from doc_scope s where s.tenant = ? and s.doc = " + doc + " and (",
				tenant);
		for (int i = 0; i < headed.size(); i++) {
			sql.add(i == 0 ? "" : " or ").add("(s.dept = ?", headed.get(i).dept());
			if (limited) {
				sql.add(" and s.amount <= ?", headed.get(i).limit());
			}
			sql.add(")");
		}
		return sql.add("))");
	}

	/** The documents a relation of the person reaches for this action, or null when no relation does. */
	private static Sql related(String action, UUID tenant, UUID me) {
		String authored = "select id from doc where tenant = ? and author = ?";
		String reviewed = "select doc as id from doc_reviewer where tenant = ? and person = ?";
		String managed = "select w.id as id from person p join doc w on w.tenant = p.tenant and w.author = p.id"
				+ " where p.tenant = ? and p.manager = ?";
		return switch (action) {
			case "view" -> new Sql().add(authored, tenant, me).add(" union ").add(reviewed, tenant, me).add(" union ")
				.add(managed, tenant, me);
			case "reject" -> new Sql().add(reviewed, tenant, me);
			case "approve_as_manager" -> new Sql().add(managed, tenant, me);
			default -> null;
		};
	}

	/** The same relations, as a condition on the document {@code d}. */
	private static Sql relation(String action, UUID me) {
		return switch (action) {
			case "view" -> new Sql().add("(d.author = ? or ", me).add(reviews(me)).add(" or ").add(manages(me)).add(")");
			case "reject" -> reviews(me);
			default -> manages(me);
		};
	}

	@FunctionalInterface
	private interface Work<T> {

		T run() throws SQLException;

	}

	private <T> T inTenant(UUID tenant, Work<T> work) throws SQLException {
		if (!this.rowSecurity) {
			return work.run();
		}
		this.db.connection.setAutoCommit(false);
		try {
			this.db.query("select set_config('app.tenant_id', ?, true)", List.of(tenant.toString()), (rows) -> 1);
			T result = work.run();
			this.db.connection.commit();
			return result;
		}
		finally {
			this.db.connection.setAutoCommit(true);
		}
	}

	@Override
	public void revoke(int tenant, Model.Head head) throws SQLException {
		Model.Tenant it = this.model.tenants.get(tenant);
		writer((db) -> db.update("delete from assignment where tenant = ? and id = ?", List.of(it.id, head.id())));
	}

	@Override
	public void restore(int tenant, Model.Head head) throws SQLException {
		Model.Tenant it = this.model.tenants.get(tenant);
		writer((db) -> db.update("insert into assignment values (?,?,?,?,?,?)", List.of(it.id, head.id(),
				it.people.get(head.person()), it.depts.get(head.dept()).id(), head.limit(), head.until())));
	}

	/** Under row-level security the reading account may not write, so the change is made as the owner. */
	private Database owner;

	void writesThrough(Database database) {
		this.owner = database;
	}

	private void writer(Change change) throws SQLException {
		change.apply(this.owner != null ? this.owner : this.db);
	}

	@FunctionalInterface
	private interface Change {

		void apply(Database db) throws SQLException;

	}

	/** Turns on row-level security for every table and makes the account the application would use. */
	static void secureRows(Database db) throws SQLException {
		try (Statement statement = db.connection.createStatement()) {
			statement.execute("create role app login password 'app' nosuperuser nocreatedb");
			for (String table : List.of("dept", "dept_closure", "person", "assignment", "denial", "doc", "doc_dept",
					"doc_scope", "doc_reviewer")) {
				statement.execute("alter table " + table + " enable row level security");
				// The sub-select makes PostgreSQL read the setting once per statement, not once per row.
				statement.execute("create policy by_tenant on " + table
						+ " using (tenant = (select nullif(current_setting('app.tenant_id', true), '')::uuid))");
				statement.execute("grant select on " + table + " to app");
			}
		}
	}

}
