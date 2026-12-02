# The Alternatives, One by One

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). The ideas behind the tools are in [authorization types](authorization-types.md); OPA has [its own file](opa-explained.md).

**None of these tools was installed or run.** Every code sample is a **sketch** to show the style, not tested code. Statements come from the pages under Sources or are marked **(general knowledge)**.

## The one rule used for all of them

> A person may approve a purchase request if they are an approver of its department **or of a department above it**, the amount is **within their limit**, and **they did not write it**.

It needs a tree, a value and an exclusion, which is what "very complex authorization" is made of.

## 1. Our own engine, as planned (in-house)

**How it works.** Java code inside the application reads rows from Kibootia's own database.

**The rule, after phases 9, 11 and 14 (sketch):**

```text
Role "Approver"  : grant purchase.requests.approve, reach "everything in scope",
                   condition "amount within the approver's limit"   <- written in Java
Assignment       : Asha, "Approver", at node "Science faculty", inheritance on
Duty rule        : not the author
```

| | |
|---|---|
| Single check | A database query, more joins as phases arrive |
| Lists | A condition added to the same query: correct paging and totals |
| Departments and teams | Phases 9 and 13 |
| The limit per person | **Weak spot.** A condition is a named Java rule with no setting an administrator can change; a per-person limit must be stored and supplied by your code, and no phase describes it |
| Tenants | Phase 16 |
| What we run | Nothing extra |

**For:** one copy of the data; changes apply on the next request; lists are natural; full control; screens built to match. **Against:** every capability is yours to write, test and secure; one team has looked at it; unproven under load. **Verdict:** best for roles, departments and direct relations. Doubtful for long chains.

## 2. OpenFGA (relationship engine)

**How it works.** A separate server stores **relationship facts** and a **model** saying what follows from them. Your application writes facts and asks questions.

```text
type department
  relations
    define parent: [department]
    define approver: [user with within_limit] or approver from parent

type purchase_request
  relations
    define department: [department]
    define author: [user]
    define can_approve: approver from department but not author

condition within_limit(amount: int, limit: int) { amount <= limit }
```

| | |
|---|---|
| Single check | A call to the server |
| Lists | "List objects": by default at most **1,000 results within 3 seconds**, with no paging described; a streaming form is limited by the deadline only |
| Departments and teams | **Its strength**, any depth |
| The limit | A stored value on the relationship, compared with the amount sent in the question |
| Tenants | Modelled as another object type, or separate stores (**general knowledge**) |
| What we run | The server and its database (PostgreSQL or MySQL) |

**For:** built for hierarchy and sharing; "who can access this?" style questions (**general knowledge**); CNCF incubating; Java SDK. **Against:** a **second copy** of who relates to what, which must be kept in step; large filtered lists are awkward; the docs note that "and" and "but not" cost more than "or"; role editing screens, validity, approvals and audit of changes are still ours. **Verdict:** **the strongest candidate if chains and nesting matter**, used for relationship questions behind our own interface.

## 3. SpiceDB (relationship engine)

**How it works.** The same family as OpenFGA, from the company AuthZed.

```text
definition department {
  relation parent: department
  relation approver: user with within_limit
  permission approve = approver + parent->approve
}

definition purchase_request {
  relation department: department
  relation author: user
  permission approve = department->approve - author
}
```

| | |
|---|---|
| Lists | "Lookup resources". Its docs warn of performance problems beyond about 10,000 results and suggest checking candidates in bulk |
| Freshness | Offers tokens ("ZedTokens") so an answer is at least as new as a change you just made; choosing speed only can give stale answers |
| What we run | The server and a datastore |

**For:** mature handling of the freshness problem; strong for deep chains; conditions ("caveats"). **Against:** the same second copy; the application must manage freshness tokens; [ADR 0056](../../decisions/0056-authorization-evaluation-engine.md) notes a weaker MySQL story. **Verdict:** a good engine; OpenFGA is the nearer fit for this project.

## 4. Cerbos (policy engine for applications)

**How it works.** A separate service with rules in YAML files. It **stores nothing**: you send the person's roles and the record's facts with each question.

```yaml
resourcePolicy:
  resource: purchase_request
  version: default
  rules:
    - actions: ["approve"]
      effect: EFFECT_ALLOW
      roles: ["approver"]
      condition:
        match:
          all:
            of:
              - expr: R.attr.departmentId in P.attr.approverOf
              - expr: R.attr.amount <= P.attr.approvalLimit
              - expr: R.attr.authorId != P.id
```

| | |
|---|---|
| Lists | **Good**: `PlanResources` returns a query plan you turn into a database filter |
| Departments | You work out "which departments is this person above" and send it |
| Tenants | "Scoped policies" let a tenant have stricter rules; a scoped rule cannot allow more than its parent |
| What we run | The service; no database |

**For:** readable rules; no second copy of data; list support; Java SDK. **Against:** rules are files, which suits developers and not administrators editing roles live; hierarchy is your work; one vendor. **Verdict:** the best alternative if complexity is mostly **rules on values and states**.

## 5. Cedar (policy language from AWS)

**How it works.** A policy language designed to be analysable, used as a library or through AWS's hosted service, Verified Permissions.

```cedar
permit (principal, action == Action::"approve", resource is PurchaseRequest)
when {
  resource.department in principal.approverOf &&
  resource.amount <= principal.approvalLimit &&
  resource.author != principal
};
```

| | |
|---|---|
| Hierarchy | `in` follows parent links you supply with the question |
| Lists | Partial evaluation exists; the Java binding offers it, and the Rust documentation marks parts experimental |
| Java | Works through a **native library**; its README says it "typically lags behind the newest Cedar features" |

**For:** clear, safe language; no service needed. **Against:** native code in every build; you supply all the facts; weak list support from Java. **Verdict:** a candidate only if administrator-written conditions are ever needed.

## 6. Casbin (library)

**How it works.** A library inside your application. A **model file** says how matching works; **policy rows** hold the facts.

| | |
|---|---|
| Tenants | Built-in "domains": the same user has different roles in different tenants |
| Hierarchy | Role and resource inheritance (**general knowledge**) |
| Lists | Weak (**general knowledge**) |
| What we run | Nothing extra |

**For:** light; many models; no service. **Against:** a second description of the model beside ours; lists and safeguards remain yours. **Verdict:** would replace the smallest part of what we have. Not worth it.

## 7. Spring Security ACL

**How it works.** Part of the Spring framework we already use: per-record entries in database tables.

**For:** no new product; fine for "share this record". **Against:** no departments in the sense we need, no value rules, many rows, little active development (**general knowledge**). It cannot express the example rule. **Verdict:** no.

## 8. Keycloak Authorization Services

**How it works.** Keycloak, already our sign-in server, can also hold resources and policies and answer permission questions.

**For:** no new service. **Against:** your records must be mirrored into the sign-in server; filtering your own lists is awkward (**general knowledge**); it ties authorization to one identity product, which requirement AUTH-039 rules out. **Verdict:** no.

## 9. Hosted services

Auth0 FGA, AuthZed Cloud, Permit.io, Oso Cloud, WorkOS FGA, Amazon Verified Permissions, Cerbos Hub (**general knowledge**; prices and features not checked).

**For:** someone else runs it; often good screens. **Against:** a bill; every request depends on them; permission data lives outside; a starter kit that others copy should not require a vendor. **Verdict:** no as a default; a fork may choose one.

## Side by side, judged for very complex authorization

A judgement to help choose, **not a measurement**.

| | Ours (planned) | OpenFGA | SpiceDB | Cerbos | Cedar | OPA | Casbin |
|---|---|---|---|---|---|---|---|
| Department trees | Good | **Best** | **Best** | You compute | Good | You compute | Fair |
| Chains of relations | **Weak** | **Best** | **Best** | Weak | Fair | Weak | Weak |
| Rules on values and states | Java, fixed | Fair | Fair | **Best** | **Best** | **Best** | Fair |
| Filtered, paged lists | **Best** | Limited | Limited | Good | Weak | Possible | Weak |
| Admins edit roles live | **Yes** | Build it | Build it | No | Build it | Build it | Partly |
| One copy of the data | **Yes** | No | No | Yes | Yes | No | Yes |
| Extra service | **No** | Yes | Yes | Yes | No | Yes | No |
| Tried by many users | **No** | Yes | Yes | Yes | Yes | Yes | Yes |

## Recommendation

**No single tool wins every row.** For your aim, very complex authorization:

1. **Keep Kibootia as the owner of the data, the screens, the safeguards and the interface.** No tool above supplies delegation, approval of changes, or your role administration.
2. **Keep the interface `PolicyDecisionPoint` clean**, so an engine can sit behind it.
3. **Measure before building phase 9.** The planned comparison ([ADR 0056](../../decisions/0056-authorization-evaluation-engine.md)) has not run, and its two scenarios are too simple for your aim. Add: departments **at least five deep**; a **chain** rule ("manager of the author"); a rule with a **per-person limit**; **two tenants**; and **100,000 records**, paged.
4. **If our queries handle those well, stay in-house.** If chains or depth fail, put **OpenFGA** behind the interface for relationship questions only, fed from Kibootia's tables.
5. **Keep OPA as the outside brake.** Keep value rules as Java conditions until there is a real need for editable ones.

**My expectation, not tested:** departments and direct relations will be fine in-house; free-form chains are where an engine would earn its keep.

## Sources

Read on 2026-12-02.

- [OpenFGA: list objects](https://openfga.dev/docs/getting-started/perform-list-objects), [configuration defaults](https://openfga.dev/docs/getting-started/setup-openfga/configuration)
- [SpiceDB: querying data](https://authzed.com/docs/spicedb/concepts/querying-data) (as read on 2026-11-30), [API consistency](https://authzed.com/docs/reference/api-consistency) (from search results)
- [Cerbos: filtering resources](https://docs.cerbos.dev/cerbos/latest/recipes/filtering-resources), [hierarchies and multi-tenancy](https://docs.cerbos.dev/cerbos/latest/recipes/hierarchies-and-multi-tenancy) (from search results)
- [cedar-java](https://github.com/cedar-policy/cedar-java), [cedar-policy crate](https://docs.rs/cedar-policy)
- [Casbin: roles with domains](https://casbin.apache.org/docs/rbac-with-domains/)
- [Spring Security ACL](https://docs.spring.io/spring-security/reference/servlet/authorization/acls.html), [Keycloak Authorization Services](https://www.keycloak.org/docs/26.8.2/authorization_services/) (as read on 2026-11-30)
