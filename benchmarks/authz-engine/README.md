# Authorization engine measurement

Answered OQ-84 ([results](../../kibootia-docs/architecture/identity/engine-measurement.md)): can the rules of the authorization roadmap be answered fast enough by conditions in the application's own
queries, and how do other engines compare? It is not part of the application and nothing depends on it.

## What it builds

One made-up organization per tenant (two tenants): departments nested six levels below the top, 5,000 people with
managers, 100,000 documents, heads with approval limits and expiry, a department that does not inherit, and a denial.
The rules and the brute-force answers they are checked against are in `src/main/java/bench/Model.java`.

| Build | How a check and a list are answered |
|---|---|
| MySQL 8.4 | Conditions in SQL, in four shapes (`exists`, `candidates`, `precomputed`, `adaptive`) |
| PostgreSQL 17 | The same, and again with row-level security |
| OpenFGA | Relationship tuples; `batch-check` and `list-objects` |
| Cerbos | Rules in YAML; the application sends the attributes, and turns the query plan into SQL |

## Run it

It needs Java 25, Docker and several gigabytes of free memory; the workflow `engine-measurement` runs it on GitHub.

```sh
MAVEN_OPTS=-Xmx5g ./backend/mvnw -f benchmarks/authz-engine/pom.xml compile exec:java \
  "-Dexec.args=--docs=100000 --report=$PWD/report.md"
```

It exits with an error when any build gives an answer different from the brute-force one.
