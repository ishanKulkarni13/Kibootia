# 0074 Stay on MySQL after evaluating PostgreSQL

- **Type:** adr
- **Module:** platform
- **Status:** accepted
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** not applicable (a decision record). The measurement it rests on is verified (CI run 47353269478, 2026-12-04).

## Context

[ADR 0069](0069-stay-on-mysql-until-multi-tenancy.md) put the PostgreSQL evaluation before milestone 16. On 2026-12-02 the owner decided to evaluate it now, together with the engine measurement, and to move before milestone 9 if it wins. The rule was set before measuring: move if row-level security works through the application's connection pool, the Spring Modulith event registry works, PostgreSQL is no more than 20% slower than MySQL on every scenario, and no blocker appears.

## Decision

**The application stays on MySQL 8.4.** The speed condition fails, so the others no longer decide anything.

From the [engine measurement](../architecture/identity/engine-measurement.md), with the best list shape measured and PostgreSQL with row security (95th percentile):

| Scenario | MySQL | PostgreSQL | Within 20%? |
|---|---|---|---|
| List all a head of the organization may view | 20 ms | 168 ms | no, 8 times slower |
| The same for a head with a denial below | 31 ms | 123 ms | no |
| Approve up to own limit, head of the organization | 200 ms | 381 ms | no |
| One check | about 0.7 ms | about 0.4 ms | PostgreSQL faster |

Row security itself worked in the measurement: an account that names no tenant sees nothing. It was not tried in the application, and neither was the event registry.

## Alternatives considered

| Alternative | Why not chosen |
|---|---|
| Move anyway, for row security | It gives a second barrier against a forgotten tenant condition, which matters when tenants are live. Today an architecture test reads every statement for the tenant condition, and the cost is slower lists |
| Tune PostgreSQL further before deciding | Likely to narrow the gap. The rule asked for a result on the same footing, and both were tried with the same four shapes |
| Build the application port as well | Work on a result that is already decided |

## Consequences

- No change to the application. Rule 3 of ADR 0069 stays: new SQL uses forms both databases accept where one exists, and MySQL-only SQL stays in persistence classes and migrations. Milestone 9 adds `UUID_TO_BIN` and expression defaults in its migration.
- Milestone 16 does not have to run the evaluation first. It chooses how a forgotten tenant condition is made harmless on MySQL, and may reopen the database question if it cannot.
- The measurement can be repeated when either database changes much.

## Status

accepted on the owner's delegation of 2026-12-02; the rule applied is the owner's of that day. Supersedes ADR 0069.

## Related

[ADR 0011](0011-mysql-jpa-hibernate-persistence.md), [ADR 0056](0056-authorization-evaluation-engine.md), [ADR 0062](0062-reassess-the-application-database-before-multi-tenancy.md), [milestone 16](../product/roadmap/milestone-16-multi-tenancy.md).
