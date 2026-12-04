package bench;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The made-up organization every build is given, and the answers they must reach, worked out here by brute force.
 *
 * <p>Per tenant: departments nested six levels below the top one (four under each), 5,000 people each with a manager,
 * heads at every level with an approval limit and an expiry (one in ten expired), one department that does not inherit
 * from above, one person denied one department and below, and documents with one or two departments, an author and
 * sometimes a requested reviewer.
 *
 * <p>The rules. A person may <b>view</b> a document they wrote, were asked to review, whose author they manage, or that
 * lies in a department they head (headship passes down, except into a department that does not inherit). They may
 * <b>reject</b> what they were asked to review, <b>approve_as_manager</b> what someone they manage wrote, and
 * <b>approve</b> what they head, up to their limit. A denial of a department takes away everything in it and below.
 */
final class Model {

	static final String[] ACTIONS = { "view", "reject", "approve_as_manager", "approve" };

	enum Answer {
		/** The person may not even see it: 404. */
		HIDDEN,
		/** Seen, but the action is refused: 403. */
		REFUSED, ALLOWED
	}

	record Dept(UUID id, int parent, boolean inherits) {
	}

	/** A head assignment: who, which department, up to what amount, until when. */
	record Head(UUID id, int person, int dept, int limit, Instant until) {
	}

	record Denial(int person, int dept) {
	}

	record Doc(UUID id, int author, int amount, Instant createdAt, int[] depts, int reviewer) {
	}

	static final class Tenant {

		final UUID id;

		final List<Dept> depts = new ArrayList<>();

		final List<UUID> people = new ArrayList<>();

		/** Index of each person's manager, -1 for the first person. */
		int[] manager;

		final List<Head> heads = new ArrayList<>();

		final List<Denial> denials = new ArrayList<>();

		final List<Doc> docs = new ArrayList<>();

		/** For each department, itself and its ancestors, nearest first. */
		final List<int[]> above = new ArrayList<>();

		/** The same, cut where headship does not pass down. */
		final List<int[]> inherited = new ArrayList<>();

		private final Map<Integer, List<Head>> headsByPerson = new HashMap<>();

		private final Map<Integer, Set<Integer>> deniedByPerson = new HashMap<>();

		Tenant(UUID id) {
			this.id = id;
		}

		List<Head> headsOf(int person) {
			return this.headsByPerson.getOrDefault(person, List.of());
		}

		Set<Integer> deniedTo(int person) {
			return this.deniedByPerson.getOrDefault(person, Set.of());
		}

		void index() {
			this.headsByPerson.clear();
			this.deniedByPerson.clear();
			this.heads.forEach((head) -> this.headsByPerson.computeIfAbsent(head.person(), (k) -> new ArrayList<>()).add(head));
			this.denials.forEach(
					(denial) -> this.deniedByPerson.computeIfAbsent(denial.person(), (k) -> new HashSet<>()).add(denial.dept()));
		}

		private boolean denied(int person, Doc doc) {
			Set<Integer> denied = deniedTo(person);
			if (denied.isEmpty()) {
				return false;
			}
			for (int dept : doc.depts()) {
				for (int ancestor : this.above.get(dept)) {
					if (denied.contains(ancestor)) {
						return true;
					}
				}
			}
			return false;
		}

		private boolean heads(int person, Doc doc, Instant now, boolean withinLimit) {
			for (Head head : headsOf(person)) {
				if (!head.until().isAfter(now) || (withinLimit && doc.amount() > head.limit())) {
					continue;
				}
				for (int dept : doc.depts()) {
					for (int ancestor : this.inherited.get(dept)) {
						if (ancestor == head.dept()) {
							return true;
						}
					}
				}
			}
			return false;
		}

		boolean allows(String action, int person, Doc doc, Instant now) {
			if (denied(person, doc)) {
				return false;
			}
			return switch (action) {
				case "view" -> doc.author() == person || doc.reviewer() == person || this.manager[doc.author()] == person
						|| heads(person, doc, now, false);
				case "reject" -> doc.reviewer() == person;
				case "approve_as_manager" -> this.manager[doc.author()] == person;
				case "approve" -> heads(person, doc, now, true);
				default -> throw new IllegalArgumentException(action);
			};
		}

		Answer answer(String action, int person, Doc doc, Instant now) {
			if (!allows("view", person, doc, now)) {
				return Answer.HIDDEN;
			}
			return allows(action, person, doc, now) ? Answer.ALLOWED : Answer.REFUSED;
		}

		/** Every document the person may do the action on, newest first. */
		List<UUID> list(String action, int person, Instant now) {
			return this.docs.stream()
				.filter((doc) -> allows(action, person, doc, now))
				.sorted(Comparator.comparing(Doc::createdAt).reversed())
				.map(Doc::id)
				.toList();
		}

	}

	/** A person whose lists are measured, and what they are. */
	record Subject(String kind, int person) {
	}

	final List<Tenant> tenants = new ArrayList<>();

	final List<Subject> subjects = new ArrayList<>();

	/** One instant for every build and for the oracle, so that no expiry falls between two answers. */
	final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

	static UUID uuid(int tenant, int kind, long index) {
		return new UUID(((long) tenant << 48) | ((long) kind << 32), index);
	}

	static Model generate(int docsPerTenant, int peoplePerTenant, long seed) {
		Model model = new Model();
		Random random = new Random(seed);
		for (int t = 1; t <= 2; t++) {
			Tenant tenant = new Tenant(uuid(t, 0, 0));
			departments(tenant, t);
			people(tenant, t, peoplePerTenant);
			heads(model, tenant, t, random);
			documents(model, tenant, t, docsPerTenant, random);
			tenant.index();
			model.tenants.add(tenant);
		}
		// Person 0 heads the top department, 1 a department two levels down, 2 a lowest one, 3 is denied a department
		// inside what they head, and the last two head nothing.
		model.subjects.add(new Subject("head of the whole organization", 0));
		model.subjects.add(new Subject("head two levels down", 1));
		model.subjects.add(new Subject("head of a lowest department", 2));
		model.subjects.add(new Subject("head with a denial below", 3));
		model.subjects.add(new Subject("manager of eight people", 7));
		model.subjects.add(new Subject("ordinary member", peoplePerTenant - 1));
		return model;
	}

	private static void departments(Tenant tenant, int t) {
		tenant.depts.add(new Dept(uuid(t, 1, 0), -1, true));
		int from = 0;
		for (int level = 1; level <= 6; level++) {
			int to = tenant.depts.size();
			for (int parent = from; parent < to; parent++) {
				for (int child = 0; child < 4; child++) {
					// Department 6 (a child of the first level-1 department) does not inherit from above.
					int index = tenant.depts.size();
					tenant.depts.add(new Dept(uuid(t, 1, index), parent, index != 6));
				}
			}
			from = to;
		}
		for (int d = 0; d < tenant.depts.size(); d++) {
			List<Integer> all = new ArrayList<>();
			List<Integer> cut = new ArrayList<>();
			boolean passing = true;
			for (int at = d; at >= 0; at = tenant.depts.get(at).parent()) {
				all.add(at);
				if (passing) {
					cut.add(at);
					passing = tenant.depts.get(at).inherits();
				}
			}
			tenant.above.add(all.stream().mapToInt(Integer::intValue).toArray());
			tenant.inherited.add(cut.stream().mapToInt(Integer::intValue).toArray());
		}
	}

	private static void people(Tenant tenant, int t, int count) {
		tenant.manager = new int[count];
		for (int p = 0; p < count; p++) {
			tenant.people.add(uuid(t, 2, p));
			tenant.manager[p] = p == 0 ? -1 : (p - 1) / 8;
		}
	}

	private static void heads(Model model, Tenant tenant, int t, Random random) {
		Instant later = model.now.plus(365, ChronoUnit.DAYS);
		Instant before = model.now.minus(1, ChronoUnit.DAYS);
		int[] chosen = { 0, 5, tenant.depts.size() - 1, 2 };
		for (int p = 0; p < chosen.length; p++) {
			tenant.heads.add(new Head(uuid(t, 3, p), p, chosen[p], p == 0 ? 5_000 : 2_000 + random.nextInt(8_000), later));
		}
		for (int p = 10; p < 310; p++) {
			int dept = random.nextInt(tenant.depts.size());
			Instant until = random.nextInt(10) == 0 ? before : later;
			tenant.heads.add(new Head(uuid(t, 3, p), p, dept, 1_000 + random.nextInt(9_000), until));
		}
		// Person 3 heads department 2 and is denied one of its children.
		tenant.denials.add(new Denial(3, 9));
	}

	private static void documents(Model model, Tenant tenant, int t, int count, Random random) {
		int departments = tenant.depts.size();
		int people = tenant.people.size();
		for (int i = 0; i < count; i++) {
			int[] depts;
			int first = random.nextInt(departments);
			if (random.nextInt(10) < 3) {
				int second = (first + 1 + random.nextInt(departments - 1)) % departments;
				depts = new int[] { first, second };
			}
			else {
				depts = new int[] { first };
			}
			int reviewer = random.nextInt(10) < 3 ? random.nextInt(people) : -1;
			tenant.docs.add(new Doc(uuid(t, 4, i), random.nextInt(people), 1 + random.nextInt(10_000),
					model.now.minus(count - i, ChronoUnit.SECONDS), depts, reviewer));
		}
	}

}
