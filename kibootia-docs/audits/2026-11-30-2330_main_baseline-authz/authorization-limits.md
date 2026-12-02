# Authorization: Limits and Flexibility

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). Read [authorization explained](authorization-explained.md) first.

## Verdict

**Solid and flexible for "roles plus your own records". Not yet able to express "who is responsible for what".** Teams, departments, sharing, time limits and conditions are planned and not built.

If your app's rules sound like "admins can do X, normal users can manage their own things", you are covered. If they sound like "a manager of department A can approve requests from department A", you are not, yet.

## Can it do this today?

**Yes** = works now. **Code** = a developer can build it with what exists. **No** = needs new foundation work.

| Need | Today | How, or why not |
|---|---|---|
| Create and change roles without redeploying | Yes | Admin screen |
| Several roles per person | Yes | They add up |
| "Only their own records" | Yes | Reach `relation:owner` |
| "All records" for some people | Yes | Reach `all` |
| New permissions without redeploying | No | Permissions are declared in code, on purpose |
| Give one person one extra permission | Workaround | Make a role just for them; there are no direct user permissions |
| Take one action away from some people | Yes, with a switch | Deny grants; always for every record; read F2 first |
| Freeze an action for everyone, or block a person from chosen actions | Yes, optional | Open Policy Agent guardrail; editing its files needs a restart (F5) |
| A role that includes another role | No | |
| Groups or teams | No | Milestone 13 |
| "Admin of project A only" (scoped roles) | **No** | Milestone 9. The most important gap |
| Share one record with one colleague | No | Milestone 10 |
| Other relations (assignee, reviewer) | Code | Single records work; lists need extra work, below |
| Access that expires | No | Milestone 9. Policy files can refuse by date, but that is not per assignment |
| Rules about record state ("locked cannot be edited") | Code | Check in the business operation, or write a module rule; see below |
| Rules about amounts or other fields | Code | Same |
| Hide some fields of a record | No | Milestone 11 |
| Rules by network address or device | No | The policy receives identifiers only |
| Another program calls the API with its own identity | **No** | Machine tokens are rejected. Milestone 12 |
| API keys | No | |
| Several customer organisations | No | Tables are ready, nothing else. Milestone 16 |
| Act on behalf of someone (delegation) | No | Milestone 14 |
| "Second person must approve" | No | Milestones 14 and 15 |
| "The creator may not approve" | Code | Check in the business operation |
| See why someone was refused | Partly | Server log line with a reason code; no screen or API |
| Ask "who can access this record?" | No | |
| Check many records at once (bulk) | No | Each check is its own database query |
| Removal takes effect immediately | Yes | No caching |
| History of who changed roles | Yes | Audit log |

## How flexible is it, direction by direction

| Change you may want | Effort | What you touch | Risk |
|---|---|---|---|
| Add a permission | **Very low** | A line of declaration and a check | Low; startup checks catch typos |
| Add a protected record type with ownership | **Low** | Declare, describe the record, check, filter the list. Copy `notes` | Low |
| Add or reshape roles | **None** (runtime) | Admin screen | Low |
| Add a global "never" rule | **Low** | A policy file or a rule class | Low: rules can only refuse |
| Add a relation such as `assignee` | **Medium** | Declare it, put it on the record, **write the list query yourself** | Medium |
| Rules on record state, including in lists | **Medium to high** | Rule for single records, matching query condition for lists, kept in step by hand | Medium: the two can drift |
| Time-limited assignments | **Medium** | New columns, the permission query, screens | Medium |
| Teams, departments, hierarchy | **High** | New tables, decision rule, every list filter, screens | High |
| Groups | **High** | New concept for who gets roles | High |
| Machine identities | **Medium to high** | Token checks (sensitive code), new principal type | High |
| Multiple tenants | **High** | Tenant detection, jobs, administration, isolation tests | High: a mistake leaks one customer's data to another |
| Replace the engine (OpenFGA, Cerbos) | **Medium to high** | The decision-point interface, and the places listed below | Medium |

## The extension points that exist

| Plug-in point | Lets you | Limit |
|---|---|---|
| `PermissionProvider` | Declare permissions and resource types | At startup only |
| `Resource` / `ResourceRef` | Say who relates to a record | Carries IDs only, no field values |
| `ResourceRule` | Refuse in extra cases | Cannot allow; cannot hide **some** rows of a list |
| `AccessFilter` | Turn permissions into a query | Only "nothing", "everything", "related to you" |
| `PolicyDecisionPoint` | Swap the engine | See below |
| `TenantResolver` | Decide the tenant of a request | Nothing implements it yet |

### Three limits worth understanding

**1. A new relation is half automatic.** The decision on a single record handles any relation. The helper that list queries use (`AccessFilter.ownerOnly()`) handles only `owner` and raises an error for anything else. It fails safely, but a list over `assignee` needs its own query. This has never been exercised by a real feature.

**2. A rule cannot see the record's contents.** `ResourceRef` carries type, ID, tenant and relations, never fields such as status or amount. A rule that needs "is this locked?" must load the record again, or the check goes in the business operation. Rules also cannot filter lists; named conditions that do both are milestone 11.

**3. Swapping the engine is not only one interface.** Checks and list filters go through `PolicyDecisionPoint`. But `GET /me` (which tells the screens what to show) computes grants **directly from the role tables** in `RoleAssignmentService.effectiveGrantsOf`, repeating the combination rule. So an engine swap, or a new kind of rule, must be applied there too. For the same reason the screens do not know about the external policy: a button can show and then be refused.

## Traps for developers

| Trap | Detail |
|---|---|
| `require("action")` without the record | Passes for someone allowed only their own records. Only the annotation form is blocked at startup (F6) |
| A check inside a helper or lambda | The build rule does not see it |
| Long transactions | Permissions may be read as of the transaction's start, so a revocation reaches a long operation only after it ends (Inferred; recorded as S2 in the earlier security review) |
| Rate limits | Per server: two servers double the allowance |
| A second identity provider | The machine-token check relies on Keycloak's token shape (S6 of the earlier review) |

## Speed

Each decision is one database query, and a request first costs a profile lookup. There is no cache and **no measurement under load**. For small and medium internal applications this is very likely fine (Inferred). For pages that check hundreds of records one by one, it would not be: use the list filter, not a loop.

## How far against your own requirement list

The project wrote 51 requirements for where authorization should end up. By the [traceability table](../../product/requirements/authorization/traceability.md):

| Fully met | Partly | Not started | Deferred |
|---|---|---|---|
| 5 | 21 | 24 | 1 |

So authorization is at an early-to-middle stage of the **plan**, while what exists is well finished.

## The road ahead, as planned

| Milestone | Adds | Worth it when |
|---|---|---|
| 9 Scoped assignments | "Role X in department Y", expiry, hierarchy | Almost any business app with departments or projects |
| 10 Relationships | Sharing, assignees, reviewers | Collaboration features |
| 11 Conditions | State, field-level, export and bulk rules | Workflows with statuses |
| 12 Service principals | Other programs with their own limited rights | Integrations, scheduled imports |
| 13 Groups | Roles given to groups | Many users |
| 14 Delegation and duties | Acting for others, separation of duties | Approvals, compliance |
| 15 Governance | Permission bundles, approval of changes, stored decision log | Large organisations |
| 16 Multi-tenancy | Many customer organisations | Selling it as a service |
| 17 Caching | Speed | Only if measured to be needed |

## Advice

- **Do not build 9 to 17 in order just because they are listed.** Each adds code that must be kept secure. Write down the permission rules of the first real app you will build on Kibootia, then build only the phases those rules need.
- **Likely next:** milestone 9, if that app has any notion of teams or projects.
- **Before that:** fix the findings. They are small compared with what comes next.
- **Open decision:** the choice to build the engine yourself was meant to be confirmed by measuring it against OpenFGA and Cerbos before milestone 9. The measurement has not been done ([ADR 0056](../../decisions/0056-authorization-evaluation-engine.md) is still a draft).
