# Multi-Tenancy, Organizations and Teams

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md).

## The short answer

**Today: no.** The database is prepared, but one installation serves one organization.

**After all phases: yes for separate organizations with departments and teams; no for people who belong to several organizations**, and several features that software sold to businesses usually needs are not planned.

## Four words that are often mixed up

| Word | What it is | Example | In Kibootia |
|---|---|---|---|
| **Tenant** | A hard wall around data. Nothing crosses it | The company Acme, the company Globex | `tenant_id`; live in phase 16 |
| **Organization** | In products, usually another word for tenant | A "workspace" | Same as tenant |
| **Department, project** | A **place inside** a tenant that limits permissions, not data storage | Physics inside Science | Scope node, phase 9 |
| **Team, group** | A **set of people** who get roles together | The sales team | Group, phase 13 |

```text
Installation
├── Tenant: Acme                         wall: nobody here sees Globex
│   ├── Science faculty                  scope: "approver here"
│   │   └── Physics
│   └── Team "Lab managers"              group: gets roles together
│        └── Asha, Ravi
└── Tenant: Globex                       wall
```

Rule of thumb: **if two parts must never see each other's data, they are tenants. If someone above them should see both, they are departments.**

## Three ways to separate tenant data

(**General knowledge.**)

| Way | Shape | For | Against |
|---|---|---|---|
| **Shared tables** | One database; every row carries the tenant | Cheapest; one upgrade; thousands of tenants | One forgotten condition leaks data; one busy tenant slows others |
| **Schema per tenant** | One database, a set of tables each | Harder to leak; per-tenant backup easier | Every upgrade runs once per tenant |
| **Database per tenant** | A database each | Strongest wall; per-tenant restore and location | Most expensive; most to operate |

**Kibootia uses shared tables** ([ADR 0028](../../decisions/0028-tenant-ready-schema.md)). The other two are left to whoever copies the starter.

## What exists today

| Piece | State | Where |
|---|---|---|
| Every foundation table has `tenant_id` | Done | Migrations |
| Queries are filtered by tenant automatically | Done | Hibernate `@TenantId` |
| No tenant bound means no rows | Done | Tests |
| The decision point refuses another tenant's record | Done | `DefaultDecisionPoint` |
| A build rule for hand-written SQL without a tenant | Done | `TenantSqlRulesTest` |
| File keys carry the tenant | Done | ADR 0028 |
| Working out a request's tenant | **Only an interface.** Everything gets the default tenant | `platform/tenancy/TenantResolver.java` |
| Background jobs for several tenants | **No**: they name the default tenant | |
| Creating or administering tenants | **No** | |
| Tenant administrators | **No** | |

**Do not put two customers' data in one installation today.**

## What phase 16 adds

- A tenant table and a way to resolve the tenant from the token or the host name.
- Tenant administrators, and platform administrators above them.
- Creating a tenant sets up its roles and settings in one step.
- Roles, departments, groups and relationships kept per tenant, so **each tenant can have its own roles**.
- Tenant settings that may only narrow what the application allows (open question OQ-60).
- Jobs and data retention per tenant.
- A switch: with it off, everything behaves as today.
- Tests running two live tenants through every module.

## How a decision would work with tenants

Asha, in Acme, asks to approve request 42:

| Check | Fails if |
|---|---|
| 1. Tenant of the request | It cannot be worked out: refused |
| 2. Tenant of the record | It is not Acme: refused, before roles matter |
| 3. Asha's roles **in Acme** | None allows it |
| 4. Department, relation, conditions | As in [end state](end-state.md) |

The wall comes first. A wide role never crosses it. Only a platform administrator with an explicit cross-tenant grant does, audited on both sides.

## What is not planned

Found by reading the phase 16 plan, the requirements and the decisions.

| Need | State | Why you may care | Rough effort (judgement) |
|---|---|---|---|
| **One account in several organizations** | Not planned. A profile is one row, keyed by the person, with one tenant (read in the identity migration; the phase 16 plan says "a profile belongs to a tenant") | A consultant, an accountant, anyone with two employers. Slack and GitHub work this way | Medium now; large after users exist |
| Switching organization in the app | Follows from the above | | Medium |
| **Self-service sign-up of a new organization** | Not planned: platform administrators manage tenants | Needed to sell it online | Medium |
| Inviting someone into an organization | Users can be invited today; joining a second organization is not covered | | Medium |
| **Each organization's own sign-in** (company SSO) | Not planned | Large customers ask for it first | Medium to high |
| Sharing across organizations | Refused by design | Partners, guests | High, and risky |
| Organizations inside organizations (reseller, then customers) | Not planned: a tenant is the root and cannot be moved | Some business models | High |
| Limits, usage and billing per tenant | Not planned; request limits are per server, not per tenant | One tenant can use up capacity | Medium |
| Exporting or deleting one tenant completely | Only mentioned as advice before switching the feature off | Contracts and data protection law usually require it | Medium |
| Support staff acting inside a customer's tenant | Not planned as a feature | Every support team needs it, with an audit trail | Medium |

### Keycloak Organizations

Keycloak, which Kibootia already runs, has had an "Organizations" feature since version 26. According to search results of its documentation (pages not opened here): a user can belong to several organizations, invitations exist, and company sign-in can be linked to an organization; **roles per organization were still listed as not done**. It would not separate your data: that stays the application's job. ADR 0028 left it out. It is worth testing when the identity side of tenancy is designed.

## Where leaks usually happen

(**General knowledge**, with what Kibootia does.)

| Place | Risk | Cover today |
|---|---|---|
| Hand-written SQL | The automatic filter does not apply | Build rule 14 checks the strings it recognises |
| Background jobs | Run with no request, so no tenant | Planned: loop over tenants |
| File links | A key or link for another tenant | Keys carry the tenant; tests with two tenants planned |
| Counts and filter drop-downs | Reveal what lists hide | The phase plans require the same filter |
| Caches | Serve one tenant's answer to another | No authorization cache exists |
| Logs, exports, events | Mixed tenants | Planned tests |
| The way the tenant is chosen | A forged header picks the tenant | The plan trusts only a validated token or a configured host list |

## The database question

MySQL has **no row-level security**: the database itself cannot refuse another tenant's rows. PostgreSQL can. The project decided to stay on MySQL and to evaluate PostgreSQL **before phase 16** ([ADR 0069](../../decisions/0069-stay-on-mysql-until-multi-tenancy.md)). Moving gets dearer with every table added, and phases 9 to 15 add many.

## Recommendation

Your aim is a system that can handle complex authorization, so treat tenancy as a **foundation, not a last feature**:

1. **Now, as design only:** decide whether one person may belong to several organizations. Recommended: **yes**, and store membership separately from the profile. It is cheap while there are no users.
2. **Run the PostgreSQL evaluation together with the engine measurement**, before phase 9. Both affect the same queries.
3. **Pull the isolation foundations early**: resolving the tenant, per-tenant jobs and two-tenant tests, so that every later phase is built and tested with two tenants.
4. **Leave tenant administration features** where they are, after phase 15.

Changing the order needs a new decision record: the roadmap currently has phase 16 depend on phase 15.
