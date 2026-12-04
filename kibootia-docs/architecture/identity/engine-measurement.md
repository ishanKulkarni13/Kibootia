# Authorization engine measurement

- **Type:** reference
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** verified (CI run 47353269478, 2026-12-04, workflow `engine-measurement`) for the measurement itself. It measures stand-in queries in [benchmarks/authz-engine](../../../benchmarks/authz-engine/README.md), not the application's code.

Answers OQ-84: can the rules of the authorization roadmap be answered fast enough by conditions in the application's own queries? The decisions that follow from it are [ADR 0056](../../decisions/0056-authorization-evaluation-engine.md) (engine) and [ADR 0074](../../decisions/0074-stay-on-mysql-after-evaluating-postgresql.md) (database).

## What was measured

Two tenants, each with 5,461 departments nested six levels below the top, 5,000 people with managers and 100,000 documents. Four rules: view (author, requested reviewer, manager of the author, or head of a department above), reject (requested reviewer), approve as manager (a chain), and approve as head up to the person's own amount limit. A department can be cut off from above and a person can be denied a subtree. Six kinds of person ask, from the head of the whole organization to an ordinary member.

Every build answered 2,000 questions exactly as a brute-force reference does, showed nothing of the other tenant, and applied a removal on the very next question.

The targets were set before measuring: one check with a 95th percentile under 10 ms; one page of 50 with its total, from 100,000 records, under 150 ms.

The machine is a GitHub runner with 4 processors, one client at a time. The numbers compare builds; they are not a capacity statement for a production server.

## Single checks

All builds met the target. 95th percentile: MySQL 0.7 to 1.3 ms, PostgreSQL 0.2 ms (0.4 ms with row security), Cerbos with MySQL 1.9 ms, OpenFGA 4.1 ms.

## Pages with totals

95th percentile in milliseconds. "Adaptive" adds the total up from a precomputed record-and-ancestor table and takes the page either newest first or from the candidates, depending on how much the person can see. Bold misses the target.

| Rule, person | Documents matching | MySQL, adaptive | PostgreSQL with row security, adaptive | OpenFGA | Cerbos with MySQL |
|---|---|---|---|---|---|
| view, head of the organization | 95,458 | 20 | **168** | **437** | **342** |
| view, head two levels down | 8,034 | 8 | 12 | 37 | **325** |
| view, head of a lowest department | 215 | 4 | 3 | 5 | **418** |
| view, head with a denial below | 22,899 | 31 | 123 | 144 | **350** |
| view, ordinary member | 26 | 2 | 1 | 3 | **495** |
| reject, any person | up to 11 | at most 7 | at most 10 | at most 26 | at most 4 |
| approve as manager, any person | up to 171 | at most 25 | at most 12 | at most 25 | **up to 298** |
| approve up to own limit, head of the organization | 47,477 | **200** | **381** | not possible | 75 |
| approve up to own limit, head two levels down | 4,849 | **163** | 76 | not possible | 25 |
| approve up to own limit, head with a denial below | 14,751 | **355** | **212** | not possible | 54 |

The other three query shapes on MySQL, for the record:

- **exists** (walk newest first and test each record): "view" took 420 to 840 ms for everyone, including a person who sees 26 documents, because the four ways to see a document are combined with "or".
- **candidates** (gather the identifiers a person could see, then sort): 2 to 5 ms for narrow sight, 150 ms two levels down, 1.8 s for the head of the organization.
- **precomputed** (as exists, with the ancestors kept in a table): as slow as exists for "view"; the best for the amount-limited list two levels down (30 ms).

## What it means

1. The application's own queries on MySQL meet the targets for every rule that milestones 9 and 10 build, provided the list is built the right way. No single query shape is fast for everyone.
2. A list condition that combines several ways of seeing a record with "or" is slow even for people who see almost nothing. Gathering identifiers per way and uniting them is not.
3. The list with a per-person amount limit misses the target for people who see much, in the application's queries. Cerbos's plain query on the same database met it, so a query shape that meets it exists. That rule is a condition and belongs to [milestone 11](../../product/roadmap/milestone-11-conditions-and-data-operations.md), which must meet the target.
4. An external engine does not help where it matters: OpenFGA misses the broad "view" list and cannot answer the amount-limited list at all.
5. PostgreSQL is faster for single checks and slower for several lists, in the worst case eight times (view, head of the organization).

## What was not measured

- Concurrent load, writes, and the cost of keeping the precomputed table when departments move.
- A PostgreSQL version of the application: the event registry of Spring Modulith and row security through the application's connection pool were not tried. Row security was tried in the measurement only, where an account that names no tenant sees nothing.
- Groups (milestone 13).

## Run it again

See [benchmarks/authz-engine](../../../benchmarks/authz-engine/README.md). An earlier run without the adaptive shape is CI run 47333158625.
