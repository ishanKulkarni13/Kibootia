package bench;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The tables and rows, the same in MySQL and in PostgreSQL apart from the column types. {@code dept_closure} holds every
 * ancestor of every department, marked where headship does not pass; {@code doc_scope} is the precomputed alternative: a
 * row for every department whose head sees the document.
 */
final class Database {

	final Connection connection;

	final boolean postgres;

	final AtomicLong statements = new AtomicLong();

	Database(Connection connection, boolean postgres) {
		this.connection = connection;
		this.postgres = postgres;
	}

	void createSchema() throws SQLException {
		String id = this.postgres ? "uuid" : "binary(16)";
		String time = this.postgres ? "timestamptz" : "datetime(6)";
		String[] tables = {
				"create table dept (tenant {id}, id {id}, parent {id}, inherits boolean not null, primary key (tenant, id))",
				"create table dept_closure (tenant {id}, ancestor {id}, descendant {id}, depth int not null,"
						+ " blocked boolean not null, primary key (tenant, ancestor, descendant))",
				"create table person (tenant {id}, id {id}, manager {id}, primary key (tenant, id))",
				"create table assignment (tenant {id}, id {id}, person {id} not null, dept {id} not null,"
						+ " amount_limit int not null, valid_until {time} not null, primary key (tenant, id))",
				"create table denial (tenant {id}, person {id}, dept {id}, primary key (tenant, person, dept))",
				"create table doc (tenant {id}, id {id}, author {id} not null, amount int not null,"
						+ " created_at {time} not null, primary key (tenant, id))",
				"create table doc_dept (tenant {id}, doc {id}, dept {id}, primary key (tenant, doc, dept))",
				"create table doc_scope (tenant {id}, dept {id}, doc {id}, amount int not null,"
						+ " primary key (tenant, dept, doc))",
				"create table doc_reviewer (tenant {id}, doc {id}, person {id}, primary key (tenant, doc, person))" };
		String[] indexes = { "create index closure_down on dept_closure (tenant, descendant, ancestor)",
				"create index person_manager on person (tenant, manager)",
				"create index assignment_person on assignment (tenant, person, dept)",
				"create index doc_newest on doc (tenant, created_at, id)",
				"create index doc_author on doc (tenant, author, created_at)",
				"create index doc_dept_by_dept on doc_dept (tenant, dept, doc)",
				"create index doc_scope_by_doc on doc_scope (tenant, doc, dept)",
				"create index doc_scope_by_amount on doc_scope (tenant, dept, amount, doc)",
				"create index reviewer_person on doc_reviewer (tenant, person, doc)" };
		try (Statement statement = this.connection.createStatement()) {
			for (String table : tables) {
				statement.execute(table.replace("{id}", id).replace("{time}", time));
			}
			for (String index : indexes) {
				statement.execute(index);
			}
		}
	}

	void load(Model model) throws SQLException {
		this.connection.setAutoCommit(false);
		for (Model.Tenant tenant : model.tenants) {
			UUID t = tenant.id;
			try (Batch dept = new Batch("insert into dept values (?,?,?,?)");
					Batch closure = new Batch("insert into dept_closure values (?,?,?,?,?)")) {
				for (int d = 0; d < tenant.depts.size(); d++) {
					Model.Dept it = tenant.depts.get(d);
					dept.add(t, it.id(), it.parent() < 0 ? null : tenant.depts.get(it.parent()).id(), it.inherits());
					int[] above = tenant.above.get(d);
					for (int depth = 0; depth < above.length; depth++) {
						closure.add(t, tenant.depts.get(above[depth]).id(), it.id(), depth,
								depth >= tenant.inherited.get(d).length);
					}
				}
			}
			try (Batch person = new Batch("insert into person values (?,?,?)")) {
				for (int p = 0; p < tenant.people.size(); p++) {
					int manager = tenant.manager[p];
					person.add(t, tenant.people.get(p), manager < 0 ? null : tenant.people.get(manager));
				}
			}
			try (Batch assignment = new Batch("insert into assignment values (?,?,?,?,?,?)")) {
				for (Model.Head head : tenant.heads) {
					assignment.add(t, head.id(), tenant.people.get(head.person()), tenant.depts.get(head.dept()).id(),
							head.limit(), head.until());
				}
			}
			try (Batch denial = new Batch("insert into denial values (?,?,?)")) {
				for (Model.Denial it : tenant.denials) {
					denial.add(t, tenant.people.get(it.person()), tenant.depts.get(it.dept()).id());
				}
			}
			try (Batch doc = new Batch("insert into doc values (?,?,?,?,?)");
					Batch docDept = new Batch("insert into doc_dept values (?,?,?)");
					Batch scope = new Batch("insert into doc_scope values (?,?,?,?)");
					Batch reviewer = new Batch("insert into doc_reviewer values (?,?,?)")) {
				for (Model.Doc it : tenant.docs) {
					doc.add(t, it.id(), tenant.people.get(it.author()), it.amount(), it.createdAt());
					java.util.Set<Integer> scopes = new java.util.LinkedHashSet<>();
					for (int d : it.depts()) {
						docDept.add(t, it.id(), tenant.depts.get(d).id());
						for (int ancestor : tenant.inherited.get(d)) {
							scopes.add(ancestor);
						}
					}
					for (int d : scopes) {
						scope.add(t, tenant.depts.get(d).id(), it.id(), it.amount());
					}
					if (it.reviewer() >= 0) {
						reviewer.add(t, it.id(), tenant.people.get(it.reviewer()));
					}
				}
			}
			this.connection.commit();
		}
		this.connection.setAutoCommit(true);
		try (Statement statement = this.connection.createStatement()) {
			if (this.postgres) {
				statement.execute("vacuum analyze");
			}
			else {
				statement.execute("analyze table dept, dept_closure, person, assignment, denial, doc, doc_dept, doc_scope,"
						+ " doc_reviewer");
			}
		}
	}

	// --- statements ---------------------------------------------------------------------------------------------

	void bind(PreparedStatement statement, List<?> values) throws SQLException {
		for (int i = 0; i < values.size(); i++) {
			Object value = values.get(i);
			if (value instanceof UUID uuid) {
				if (this.postgres) {
					statement.setObject(i + 1, uuid);
				}
				else {
					statement.setBytes(i + 1, bytes(uuid));
				}
			}
			else if (value instanceof Instant instant) {
				statement.setTimestamp(i + 1, Timestamp.from(instant));
			}
			else {
				statement.setObject(i + 1, value);
			}
		}
	}

	/** Runs a query and reads every row, counting one statement. */
	<T> List<T> query(String sql, List<?> values, Row<T> row) throws SQLException {
		this.statements.incrementAndGet();
		try (PreparedStatement statement = this.connection.prepareStatement(sql)) {
			bind(statement, values);
			try (ResultSet rows = statement.executeQuery()) {
				List<T> result = new ArrayList<>();
				while (rows.next()) {
					result.add(row.read(rows));
				}
				return result;
			}
		}
	}

	int update(String sql, List<?> values) throws SQLException {
		try (PreparedStatement statement = this.connection.prepareStatement(sql)) {
			bind(statement, values);
			return statement.executeUpdate();
		}
	}

	UUID uuid(ResultSet rows, int column) throws SQLException {
		if (this.postgres) {
			return rows.getObject(column, UUID.class);
		}
		byte[] bytes = rows.getBytes(column);
		if (bytes == null) {
			return null;
		}
		ByteBuffer buffer = ByteBuffer.wrap(bytes);
		return new UUID(buffer.getLong(), buffer.getLong());
	}

	private static byte[] bytes(UUID uuid) {
		return ByteBuffer.allocate(16).putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits()).array();
	}

	@FunctionalInterface
	interface Row<T> {

		T read(ResultSet rows) throws SQLException;

	}

	private final class Batch implements AutoCloseable {

		private final PreparedStatement statement;

		private int pending;

		Batch(String sql) throws SQLException {
			this.statement = Database.this.connection.prepareStatement(sql);
		}

		void add(Object... values) throws SQLException {
			bind(this.statement, java.util.Arrays.asList(values));
			this.statement.addBatch();
			if (++this.pending == 5_000) {
				this.statement.executeBatch();
				this.pending = 0;
			}
		}

		@Override
		public void close() throws SQLException {
			if (this.pending > 0) {
				this.statement.executeBatch();
			}
			this.statement.close();
		}

	}

}
