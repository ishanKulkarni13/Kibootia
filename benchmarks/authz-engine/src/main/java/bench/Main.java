package bench;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Loads one made-up organization into every build, checks that each gives the answers of the oracle in {@link Model}, and
 * then times them. Writes {@code report.md}.
 *
 * <p>Options, all as {@code --name=value}: {@code docs} (per tenant), {@code people}, {@code correct} (checks compared
 * with the oracle), {@code checks} (checks timed), {@code lists} (times each list is timed), {@code engines}
 * (comma-separated: mysql, postgres, openfga, cerbos).
 */
public final class Main {

	private static final StringBuilder REPORT = new StringBuilder();

	private static final Map<String, String> OPTIONS = new HashMap<>();

	private static final List<AutoCloseable> STARTED = new ArrayList<>();

	/** The targets fixed before measuring (owner decision of 2026-12-02). */
	private static final double CHECK_P95_MS = 10;

	private static final double LIST_P95_MS = 150;

	private static final long LIST_BUDGET = Duration.ofSeconds(20).toNanos();

	private static int wrong;

	public static void main(String[] args) throws Exception {
		for (String arg : args) {
			String[] option = arg.replaceFirst("^--", "").split("=", 2);
			OPTIONS.put(option[0], option.length > 1 ? option[1] : "true");
		}
		int docs = number("docs", 100_000);
		Model model = Model.generate(docs, number("people", 5_000), 20261204L);
		Set<String> wanted = new HashSet<>(Arrays.asList(OPTIONS.getOrDefault("engines", "mysql,postgres,openfga,cerbos")
			.split(",")));
		line("# Authorization engine measurement");
		line("");
		line("%d tenants, %d documents, %d departments (6 levels under the top) and %d people each. %d processors.",
				model.tenants.size(), docs, model.tenants.getFirst().depts.size(), model.tenants.getFirst().people.size(),
				Runtime.getRuntime().availableProcessors());
		line("");
		try {
			run(model, wanted);
		}
		finally {
			Files.writeString(Path.of(OPTIONS.getOrDefault("report", "report.md")), REPORT);
		}
		if (wrong > 0) {
			System.err.println(wrong + " answers differ from the oracle; see the report.");
		}
		// Not left to the drivers' and the clients' own threads: the containers are removed by Testcontainers when the
		// process ends.
		System.exit(wrong > 0 ? 1 : 0);
	}

	private static String with(String url, String options) {
		return url + (url.indexOf('?') < 0 ? "?" : "&") + options;
	}

	/** Holds on to what must live until the end. */
	private static <T extends AutoCloseable> T keep(T started) {
		STARTED.add(started);
		return started;
	}

	@SuppressWarnings("resource")
	private static void run(Model model, Set<String> wanted) throws Exception {
		List<Engine> engines = new ArrayList<>();
		List<SqlEngine> mysqlShapes = new ArrayList<>();
		Database mysql = null;
		if (wanted.contains("mysql") || wanted.contains("cerbos")) {
			MySQLContainer container = keep(new MySQLContainer("mysql:8.4")
				.withCommand("--innodb-buffer-pool-size=1G", "--innodb-flush-log-at-trx-commit=2"));
			container.start();
			Connection connection = keep(DriverManager.getConnection(
					with(container.getJdbcUrl(), "rewriteBatchedStatements=true&useServerPrepStmts=true&cachePrepStmts=true"),
					container.getUsername(), container.getPassword()));
			mysql = new Database(connection, false);
			load(mysql, model, "MySQL");
			if (wanted.contains("mysql")) {
				for (SqlEngine.Shape shape : SqlEngine.Shape.values()) {
					mysqlShapes.add(new SqlEngine(mysql, model, shape, false, "MySQL, " + shape.name().toLowerCase(Locale.ROOT)));
				}
				engines.addAll(mysqlShapes);
			}
		}
		if (wanted.contains("postgres")) {
			PostgreSQLContainer container = keep(new PostgreSQLContainer("postgres:17.11"));
			container.withCommand("postgres", "-c", "shared_buffers=1GB", "-c", "synchronous_commit=off", "-c",
					"work_mem=64MB");
			container.start();
			String url = with(container.getJdbcUrl(), "reWriteBatchedInserts=true");
			Connection owner = keep(DriverManager.getConnection(url, container.getUsername(), container.getPassword()));
			Database db = new Database(owner, true);
			load(db, model, "PostgreSQL");
			for (SqlEngine.Shape shape : SqlEngine.Shape.values()) {
				engines.add(new SqlEngine(db, model, shape, false, "PostgreSQL, " + shape.name().toLowerCase(Locale.ROOT)));
			}
			SqlEngine.secureRows(db);
			Connection app = keep(DriverManager.getConnection(url, "app", "app"));
			Database restricted = new Database(app, true);
			long unscoped = restricted.query("select count(*) from doc", List.of(), (rows) -> rows.getLong(1)).getFirst();
			line("Row-level security: the application account asking for every document without naming a tenant sees %d.",
					unscoped);
			line("");
			if (unscoped != 0) {
				wrong++;
			}
			for (SqlEngine.Shape shape : SqlEngine.Shape.values()) {
				SqlEngine secured = new SqlEngine(restricted, model, shape, true,
						"PostgreSQL with row security, " + shape.name().toLowerCase(Locale.ROOT));
				secured.writesThrough(db);
				engines.add(secured);
			}
		}
		if (wanted.contains("openfga")) {
			engines.add(openFga(model));
		}
		if (wanted.contains("cerbos")) {
			GenericContainer<?> cerbos = keep(new GenericContainer<>("ghcr.io/cerbos/cerbos:0.58.0")
				.withCopyFileToContainer(MountableFile.forClasspathResource("policies/doc.yaml"), "/policies/doc.yaml")
				.withExposedPorts(3592)
				.waitingFor(Wait.forHttp("/_cerbos/health").forPort(3592)));
			cerbos.start();
			SqlEngine writer = new SqlEngine(mysql, model, SqlEngine.Shape.EXISTS, false, "writer");
			engines.add(new CerbosEngine(new Http("http://" + cerbos.getHost() + ":" + cerbos.getMappedPort(3592)), mysql,
					model, writer));
		}
		Map<String, List<UUID>> expected = new HashMap<>();
		for (Engine engine : engines) {
			System.out.println("== " + engine.name());
			line("## %s", engine.name());
			line("");
			try {
				correctness(engine, model);
				revocation(engine, model);
				checks(engine, model);
				lists(engine, model, expected);
			}
			catch (Exception failure) {
				failure.printStackTrace();
				line("**Failed:** %s", failure.getMessage());
				wrong++;
			}
			line("");
		}
	}

	private static void load(Database db, Model model, String name) throws Exception {
		long start = System.nanoTime();
		db.createSchema();
		db.load(model);
		line("Loading %s took %.0f s.", name, (System.nanoTime() - start) / 1e9);
		line("");
	}

	@SuppressWarnings("resource")
	private static Engine openFga(Model model) throws Exception {
		Network network = keep(Network.newNetwork());
		PostgreSQLContainer store = keep(new PostgreSQLContainer("postgres:17.11"));
		store.withNetwork(network).withNetworkAliases("fga-db");
		store.withCommand("postgres", "-c", "shared_buffers=1GB", "-c", "synchronous_commit=off", "-c",
				"max_connections=200");
		store.start();
		String uri = "postgres://" + store.getUsername() + ":" + store.getPassword() + "@fga-db:5432/"
				+ store.getDatabaseName() + "?sslmode=disable";
		Map<String, String> environment = Map.of("OPENFGA_DATASTORE_ENGINE", "postgres", "OPENFGA_DATASTORE_URI", uri,
				"OPENFGA_DATASTORE_MAX_OPEN_CONNS", "100", "OPENFGA_LIST_OBJECTS_MAX_RESULTS", "1000000",
				"OPENFGA_LIST_OBJECTS_DEADLINE", "120s", "OPENFGA_REQUEST_TIMEOUT", "150s", "OPENFGA_HTTP_UPSTREAM_TIMEOUT",
				"150s", "OPENFGA_LOG_LEVEL", "warn");
		try (GenericContainer<?> migrate = new GenericContainer<>("openfga/openfga:v1.23.0").withNetwork(network)
			.withEnv(environment)
			.withCommand("migrate")
			.withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(2)))) {
			migrate.start();
		}
		GenericContainer<?> server = keep(new GenericContainer<>("openfga/openfga:v1.23.0").withNetwork(network)
			.withEnv(environment)
			.withCommand("run")
			.withExposedPorts(8080)
			.waitingFor(Wait.forHttp("/healthz").forPort(8080)));
		server.start();
		OpenFgaEngine engine = new OpenFgaEngine(
				new Http("http://" + server.getHost() + ":" + server.getMappedPort(8080)), model);
		long start = System.nanoTime();
		engine.load();
		line("Copying %d relationship tuples into OpenFGA took %.0f s.", engine.tuples, (System.nanoTime() - start) / 1e9);
		line("");
		return engine;
	}

	// --- correctness --------------------------------------------------------------------------------------------

	private record Question(int tenant, int person, String action, Model.Doc doc) {
	}

	private static Map<String, List<Question>> questions = new HashMap<>();

	/**
	 * Random questions, half of them about documents the person can see, because a random pair of a person and a
	 * document is nearly always a refusal. The same questions for every build.
	 */
	private static List<Question> questions(Model model, int count) {
		return questions.computeIfAbsent("q" + count, (key) -> {
			Random random = new Random(7);
			List<Question> result = new ArrayList<>();
			Map<String, List<UUID>> visible = new HashMap<>();
			List<Map<UUID, Model.Doc>> byId = new ArrayList<>();
			for (Model.Tenant tenant : model.tenants) {
				Map<UUID, Model.Doc> docs = new HashMap<>();
				tenant.docs.forEach((doc) -> docs.put(doc.id(), doc));
				byId.add(docs);
			}
			while (result.size() < count) {
				int t = random.nextInt(model.tenants.size());
				Model.Tenant tenant = model.tenants.get(t);
				int person = random.nextBoolean() ? model.subjects.get(random.nextInt(model.subjects.size())).person()
						: tenant.heads.get(random.nextInt(tenant.heads.size())).person();
				String action = Model.ACTIONS[random.nextInt(Model.ACTIONS.length)];
				List<UUID> seen = visible.computeIfAbsent(t + ":" + person,
						(k) -> tenant.list("view", person, model.now));
				Model.Doc doc = !seen.isEmpty() && random.nextBoolean() ? byId.get(t).get(seen.get(random.nextInt(seen.size())))
						: tenant.docs.get(random.nextInt(tenant.docs.size()));
				result.add(new Question(t, person, action, doc));
			}
			return result;
		});
	}

	private static void correctness(Engine engine, Model model) throws Exception {
		List<Question> asked = questions(model, number("correct", 2_000));
		Map<Model.Answer, Integer> seen = new HashMap<>();
		int differ = 0;
		for (Question q : asked) {
			Model.Answer truth = model.tenants.get(q.tenant()).answer(q.action(), q.person(), q.doc(), model.now);
			Model.Answer answer = engine.check(q.tenant(), q.person(), q.action(), q.doc());
			seen.merge(truth, 1, Integer::sum);
			if (answer != truth) {
				if (differ++ < 5) {
					line("- wrong: tenant %d, person %d, %s: %s, should be %s", q.tenant(), q.person(), q.action(), answer, truth);
				}
			}
		}
		// A person of one tenant and a document of the other: it must not exist for them.
		int leaks = 0;
		for (int p : new int[] { 0, 1, 2, 7 }) {
			for (int i = 0; i < 25; i++) {
				Model.Doc foreign = model.tenants.get(1).docs.get(i);
				if (engine.check(0, p, "view", foreign) != Model.Answer.HIDDEN) {
					leaks++;
				}
			}
		}
		wrong += differ + leaks;
		line("Correctness: %d of %d answers match (%s). Across tenants: %d of 100 questions answered anything but hidden.",
				asked.size() - differ, asked.size(), seen, leaks);
	}

	/** Takes away a headship and asks again at once. */
	private static void revocation(Engine engine, Model model) throws Exception {
		Model.Tenant tenant = model.tenants.getFirst();
		Model.Head head = tenant.headsOf(1).getFirst();
		Model.Doc doc = tenant.docs.stream()
			.filter((d) -> tenant.allows("view", 1, d, model.now) && d.author() != 1 && d.reviewer() != 1
					&& tenant.manager[d.author()] != 1)
			.findFirst()
			.orElseThrow();
		Model.Answer before = engine.check(0, 1, "view", doc);
		engine.revoke(0, head);
		Model.Answer after = engine.check(0, 1, "view", doc);
		engine.restore(0, head);
		Model.Answer again = engine.check(0, 1, "view", doc);
		boolean right = before == Model.Answer.ALLOWED && after == Model.Answer.HIDDEN && again == Model.Answer.ALLOWED;
		if (!right) {
			wrong++;
		}
		line("Revocation: %s, then %s on the very next question, then %s once given back: %s.", before, after, again,
				right ? "right" : "WRONG");
	}

	// --- timing -------------------------------------------------------------------------------------------------

	private static void checks(Engine engine, Model model) throws Exception {
		List<Question> asked = questions(model, number("checks", 2_000));
		for (Question q : asked.subList(0, Math.min(200, asked.size()))) {
			engine.check(q.tenant(), q.person(), q.action(), q.doc());
		}
		long[] times = new long[asked.size()];
		long trips = engine.roundTrips();
		for (int i = 0; i < times.length; i++) {
			Question q = asked.get(i);
			long start = System.nanoTime();
			engine.check(q.tenant(), q.person(), q.action(), q.doc());
			times[i] = System.nanoTime() - start;
		}
		double perCheck = (engine.roundTrips() - trips) / (double) times.length;
		double p95 = percentile(times, 95);
		line("Check: p50 %.2f ms, p95 %.2f ms, p99 %.2f ms; %.1f round trips each. Target p95 < %.0f ms: %s.",
				percentile(times, 50), p95, percentile(times, 99), perCheck, CHECK_P95_MS, p95 < CHECK_P95_MS ? "met" : "MISSED");
		line("");
	}

	private static void lists(Engine engine, Model model, Map<String, List<UUID>> expected) throws Exception {
		line("| Action | Who | Matching | p50 ms | p95 ms | Page and total | Target p95 < %.0f ms |", LIST_P95_MS);
		line("|---|---|---|---|---|---|---|");
		int repeats = number("lists", 20);
		for (String action : Model.ACTIONS) {
			for (Model.Subject subject : model.subjects) {
				int t = action.length() % 2 == 0 ? 0 : 1;
				List<UUID> truth = expected.computeIfAbsent(t + ":" + action + ":" + subject.person(),
						(key) -> model.tenants.get(t).list(action, subject.person(), model.now));
				try {
					long[] times = new long[repeats];
					int done = 0;
					long spent = 0;
					Engine.Page page = null;
					// A slow list is asked fewer times, once at the least.
					while (done < repeats && (done == 0 || spent < LIST_BUDGET)) {
						long start = System.nanoTime();
						page = engine.list(t, subject.person(), action);
						times[done] = System.nanoTime() - start;
						spent += times[done++];
					}
					long[] measured = Arrays.copyOf(times, done);
					boolean right = page.total() == truth.size()
							&& page.ids().equals(truth.subList(0, Math.min(Engine.PAGE, truth.size())));
					if (!right) {
						wrong++;
					}
					double p95 = percentile(measured, 95);
					line("| %s | %s | %d | %.1f | %.1f | %s | %s |", action, subject.kind(), truth.size(), percentile(measured, 50),
							p95, right ? "right" : "WRONG (total " + page.total() + ")", p95 < LIST_P95_MS ? "met" : "MISSED");
				}
				catch (Engine.Unsupported why) {
					line("| %s | %s | %d | - | - | not possible: %s | - |", action, subject.kind(), truth.size(), why.getMessage());
				}
				catch (IOException failure) {
					line("| %s | %s | %d | - | - | failed: %s | MISSED |", action, subject.kind(), truth.size(),
							failure.getMessage().replace('|', '/').replace('\n', ' '));
				}
			}
		}
	}

	private static double percentile(long[] times, int percent) {
		long[] sorted = times.clone();
		Arrays.sort(sorted);
		int index = (int) Math.ceil(percent / 100.0 * sorted.length) - 1;
		return sorted[Math.max(0, index)] / 1e6;
	}

	private static int number(String name, int otherwise) {
		return Integer.parseInt(OPTIONS.getOrDefault(name, Integer.toString(otherwise)));
	}

	private static void line(String format, Object... values) {
		String text = values.length == 0 ? format : String.format(Locale.ROOT, format, values);
		REPORT.append(text).append('\n');
		System.out.println(text);
	}

}
