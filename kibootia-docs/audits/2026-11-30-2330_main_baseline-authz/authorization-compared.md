# Authorization: Compared With Other Approaches

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). Statements about other products come from their documentation as read on 2026-11-30 (listed under Sources) or, where marked **(general knowledge)**, were not re-checked. **None of the other products was installed or tested.**

## Six rules to compare with

| | Rule |
|---|---|
| R1 | Any signed-in user may create a note |
| R2 | A person edits only their own notes |
| R3 | A team lead edits the notes of their team |
| R4 | Nobody edits a note once it is locked |
| R5 | A person shares one note with one colleague |
| R6 | During a change freeze, nobody erases users |

Kibootia today: **R1 yes, R2 yes, R3 no, R4 by code, R5 no, R6 yes** (optional policy).

## The families

### 1. Hard-coded role checks

```java
if (user.hasRole("ADMIN") || note.ownerId().equals(user.id())) { ... }
```

The most common approach in quickly built apps **(general knowledge)**. Fast to start; rules end up scattered, changing who may do what needs a redeploy, and nothing proves a check was not forgotten.

**Compared:** Kibootia is clearly beyond this: roles are data, decisions are central, forgotten checks fail the build.

### 2. Role-based access control (RBAC): our base

People get roles, roles carry permissions. Understood by everyone, easy to audit. Weak spot: "a manager **of department A**" tends to produce one role per department ("role explosion").

**Compared:** this is what we are, plus "own records".

### 3. Attribute-based access control (ABAC)

Decisions from facts about the person, the record and the situation: "allow if `note.status != locked` and `user.department == note.department`".

Very expressive (R3, R4). Harder to answer "who can access this?", and lists need conditions translated into queries.

**Compared:** we have only three built-in facts (verified email, tenant, ownership). Named conditions are milestone 11. The OWASP cheat sheet says "ABAC and ReBAC should typically be preferred for application development" over plain RBAC, so this is a real gap against recommended practice for complex apps.

### 4. Relationship-based access control (ReBAC), the "Google Zanzibar" style

Permissions follow links: "Alice is a member of team T; team T owns folder F; note N is in F". Natural for R3 and R5. Products: **OpenFGA** and **SpiceDB**.

```text
note:42#editor@team:sales#member      (members of the sales team may edit note 42)
```

| | OpenFGA | SpiceDB |
|---|---|---|
| Runs as | Separate server with its own database | Separate server with its own database |
| Governance | CNCF incubating project since 2025 | Open source, from AuthZed |
| Lists | A "list objects" call bounded by a deadline and a maximum | Its docs warn that looking up resources for list filtering "can cause performance problems when more than 10k results are involved", and suggest checking candidates in bulk instead |

The price: your application must keep a **second copy** of who-relates-to-what in step, and run another service.

**Compared:** we have exactly one relation (`owner`), read from the record itself, so there is nothing to keep in step and lists are ordinary database queries.

### 5. Policy-as-code: OPA, Cedar, Cerbos

Rules written in a policy language, kept apart from application code.

| | What it is | Notes |
|---|---|---|
| **OPA** (Rego language) | General policy engine, a separate service | Can turn a policy into a database filter through partial evaluation |
| **Cedar** | Policy language from AWS, usable as a library; AWS also sells it as Amazon Verified Permissions | CNCF sandbox project since 2025 |
| **Cerbos** | Authorization service with YAML policies | Stores no data; can return a query plan that becomes a database filter |

Good for R4 and R6; reviewable in version control. Weak for roles that **administrators** edit at runtime, since policies are files.

**Compared:** we use OPA **only as a brake** (R6): it can refuse what roles allow and never grant. That is a conservative, sensible use. One correction to the project's own record: [ADR 0056](../../decisions/0056-authorization-evaluation-engine.md) marks OPA's list filtering as "partly, not re-checked"; its documentation does describe producing SQL filters.

### 6. Spring Security's own tools

- `@PreAuthorize("hasRole('ADMIN')")`: family 1 in a tidier form.
- **Spring Security ACL**: each record has its own list of who may do what. Handles R5; handles team or condition rules poorly; many rows to maintain.

**Compared:** we use Spring Security for token checking and to run our annotation, and our own model for decisions.

### 7. Casbin

A library inside your app supporting RBAC, ABAC and ReBAC through a model file. It does not manage users or the list of roles. A reasonable alternative to our decision point; you would still build the screens and safeguards **(that conclusion is ours)**.

### 8. Keycloak Authorization Services

Keycloak, which we already run, can also hold resources, scopes and policies and issue tokens carrying permissions.

For: no new service. Against: ties your permissions to one identity product, and filtering your own lists by them is awkward **(general knowledge)**. The project rejected it for that reason.

### 9. Hosted services

Auth0 FGA, Permit.io, Oso Cloud, WorkOS FGA, Amazon Verified Permissions, AuthZed Cloud, Cerbos Hub **(general knowledge; features and prices not checked)**. Less to operate, often good screens. Against: a monthly bill, every request depends on someone else's service, and your permission data lives outside. For a starter kit that others copy, a required vendor is a poor fit.

## Side by side

This table is a judgement to help you choose, not a measurement. "Lists" means: can it filter a page of results correctly in your database?

| | Ours | Hard-coded | ABAC engine | Zanzibar style | Policy engine | Spring ACL |
|---|---|---|---|---|---|---|
| R2 own records | Yes | Yes | Yes | Yes | Yes | Yes |
| R3 teams | **No** | By hand | Yes | **Best** | Yes | Poor |
| R4 record state | By code | By hand | **Best** | Possible (conditions) | **Best** | No |
| R5 sharing | **No** | By hand | Awkward | **Best** | Awkward | Yes |
| Admins edit roles at runtime | **Yes** | No | Varies | Build it yourself | Mostly no | Build it yourself |
| Lists | **Simple** | By hand | Needs translation | Harder at scale | Needs translation | Joins |
| Extra service to run | **No** | No | Often | Yes | Yes | No |
| Second copy of data | **No** | No | No | **Yes** | Sometimes | No |
| Screens for administrators included | **Yes** | No | Hosted ones | Varies | Mostly no | No |
| Audit and reasons | Yes | No | Yes | Partly | Yes | No |
| Effort to extend far | **High: you write it** | Very high | Medium | Medium | Medium | High |
| Proven by many users | **No: only your tests** | | Yes | Yes | Yes | Yes |

## Why our approach is a defensible choice

1. **One copy of the truth.** What an administrator edits is exactly what a decision reads. No synchronisation to break.
2. **Lists are correct and cheap to write**, which external engines find hardest.
3. **Nothing extra to run** for someone who copies the starter.
4. **The pieces that matter for safety are there**: default deny, fail closed, reason codes, escalation safeguards, build-time checks, a swappable interface.
5. **A way out exists**: the decision point is an interface.

## What it costs, honestly

1. **Everything beyond roles and ownership, you must write**: hierarchy, groups, sharing, conditions. Mature engines already have them.
2. **Home-made security code has had one set of eyes.** The findings here are the sort of gap that appears. Established engines have had far more scrutiny.
3. **"Do not build your own authorization" is common advice** **(general knowledge)**. What we built is small and clear enough to be reasonable today. The risk grows with each milestone.
4. **The comparison that was meant to justify it has not been run** (the measurement of ADR 0056).

## When to reconsider

| If your app needs | Look at |
|---|---|
| Roles and own records | Stay as you are |
| Departments or projects, one or two levels | Build milestone 9 in-house; still reasonable |
| Google-Drive-like sharing, nested folders and teams | OpenFGA or SpiceDB behind our interface |
| Rich rules written and reviewed by a security team | Cedar or Cerbos |
| No wish to operate any of it | A hosted service |

A sensible rule: **run the planned measurement before writing milestone 9**, because that is where in-house work starts to get hard.

## Sources

- [OWASP Authorization Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)
- [OpenFGA becomes a CNCF incubating project](https://www.cncf.io/blog/2025/11/11/openfga-becomes-a-cncf-incubating-project/)
- [OpenFGA: list objects](https://openfga.dev/docs/getting-started/perform-list-objects)
- [SpiceDB: querying data](https://authzed.com/docs/spicedb/concepts/querying-data)
- [Cerbos: filtering resources](https://docs.cerbos.dev/cerbos/latest/recipes/filtering-resources)
- [OPA: data filtering](https://www.openpolicyagent.org/docs/filtering)
- [Cedar joins CNCF as a sandbox project](https://aws.amazon.com/blogs/opensource/cedar-joins-cncf-as-a-sandbox-project)
- [Keycloak 26.8 Authorization Services](https://www.keycloak.org/docs/26.8.2/authorization_services/)
- [Spring Security ACL](https://docs.spring.io/spring-security/reference/servlet/authorization/acls.html)
- [Apache Casbin overview](https://casbin.apache.org/docs/overview/)
