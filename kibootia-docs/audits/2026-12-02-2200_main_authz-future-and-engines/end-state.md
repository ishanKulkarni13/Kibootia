# When Every Phase Is Complete

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). Everything about the future is **Inferred from the plans**: phases 9 to 17 are documents, not code, and each still gets its own design decision.

## The short version

You would have a strong **business-application** authorization system: roles at departments and projects, links to single records, rules written by developers, teams, delegation, duty rules, governance and tenants.

You would **not** have a general relationship engine. Anything that means "follow a chain of links" or "let an administrator tune a rule" stays developer work or is missing.

## Can it answer "may this user do this to that item?"

**Yes, and it already has that shape today:**

```java
authorization.require("notes.notes.update", note);   // this user, this action, this item
```

The phases do not change the question. They add **more ways to answer yes**.

## One request after all phases

"May Asha approve purchase request 42?"

```text
 1. Token checked: who is calling (a person, or a registered program)
 2. Tenant resolved: which organization
 3. Account active?
 4. Collect Asha's assignments: direct, through groups (and groups in groups),
    and delegations from others; keep only those valid right now
 5. Collect the grants of those roles for "approve"
 6. Any deny?                       -> no
 7. Record in another tenant?       -> no
 8. Does a grant reach it?  under a department where Asha holds the role,
                            or through a relation Asha has to this record
 9. Are the grant's conditions true?   ("state is submitted", "within limit")
10. Does a duty rule forbid it?        ("not the author")
11. Does a module rule or the outside policy object?
12. Answer with a reason; record it
```

For a list ("which requests may Asha approve?") the same facts become one database filter, so paging stays correct.

Today step 4 is one simple query. After all phases it follows groups, nesting, delegations and dates, and step 8 walks a tree. **No speed target or measurement exists until phase 17** (the phase 9 plan records its cost).

## Hard scenarios

**Yes** = a phase says it does this. **Partly** = some of it, or by developer code. **Unclear** = a requirement asks for it but no phase plan describes how. **No** = not planned.

| # | Scenario | Today | After all phases | Phase | Note |
|---|---|---|---|---|---|
| 1 | A head sees their own department's records, paged | No | **Yes** | 9 | |
| 2 | A record belongs to several departments at once | No | **Yes** | 9 | |
| 3 | A role that ends on 30 June | No | **Yes** | 9 | |
| 4 | Only the requested reviewer may reject | No | **Yes** | 10 | |
| 5 | Share one record with one person | No | **Yes** | 10 | No share button for end users is planned |
| 6 | Share with a team | No | **Yes** | 10, 13 | |
| 7 | Editable only while a draft | Code | **Yes** | 11 | A developer writes each rule |
| 8 | Hide the salary field | No | **Yes** | 11 | |
| 9 | View allowed, export refused | No | **Yes** | 11 | |
| 10 | Cannot approve your own | Code | **Yes** | 14 | |
| 11 | Cannot hold "requester" and "approver" together | No | **Yes** | 14 | |
| 12 | Cover for a colleague for a week | No | **Yes** | 14 | |
| 13 | A program that may only create invoices | No | **Yes** | 12 | |
| 14 | Changing admin rights needs a second person | No | **Yes** | 15 | |
| 15 | Two organizations fully separated | No | **Yes** | 16 | |
| 16 | Two people must approve | Code | **Partly** | 14 | Kibootia says who may approve; your application counts |
| 17 | Approve up to **a limit that differs per person** | Code | **Partly** | 11 | Conditions take no setting an administrator can change |
| 18 | Only from the office network, or in work hours | Code | **Partly** | 11 | Each use case must pass the fact in |
| 19 | "Why was Asha refused?" | Server log | **Partly** | 15 | A stored decision log; no simulator |
| 20 | Folders or projects nested to **any depth** | No | **Unclear** | 9 | Scope types have a declared order; nothing says a type may contain itself |
| 21 | "Stop inheriting here" on one folder or department | No | **Unclear** | 9 | AUTH-007 asks for it; the plan switches inheritance per type and per action only |
| 22 | Block someone in one department only | No | **Unclear** | 9 | How a deny behaves at a department is not stated |
| 23 | **Chain**: "the manager of the author may approve" | Code | **Partly** | 10, 11 | Only as a hand-written condition with its own query |
| 24 | "Who can see this record?" | No | **No** | | Simulation (AUTH-023) is deferred |
| 25 | One account in several organizations | No | **No** | | See [multi-tenancy](multi-tenancy.md) |
| 26 | Share with someone in another organization | No | **No** | | Another tenant's record is refused by design |
| 27 | "Anyone with the link" | No | **No** | | |
| 28 | Another application asks Kibootia "may they?" | No | **No** | | The engine stays inside the application, by decision |

Of 28: **15 yes, 5 partly, 3 unclear, 5 no.**

## The gaps that matter for your aim

You asked for very complex authorization. In order of importance:

| Gap | Why it matters | What adding it would take | When to decide |
|---|---|---|---|
| **Chains of relations** (23) | The mark of truly complex models | Large. Either a path mechanism of our own or a relationship engine | **Before phase 9**, with the engine measurement |
| **Nesting to any depth, and stopping inheritance** (20, 21) | Folders, sub-projects, reporting lines | Small to medium if decided now: phase 9 already plans a table of ancestors | In the phase 9 design |
| **One account, several organizations** (25) | Normal for software sold to businesses | Medium now, large later: it changes how a user is stored | Before phase 9 |
| **Settings on conditions** (17) | Limits, thresholds, regions | Medium | In the phase 11 design |
| **"Who can access this?"** (24) | Audits and incident response ask it | Medium to large | Phase 15 |
| **Asking from outside** (28) | Needed once there is a second service | Medium: an HTTP form of the existing question, with machine identities | After phase 12 |
| Link sharing, cross-tenant sharing (26, 27) | Only for collaboration products | Medium each | When a product needs them |

None of these is a criticism of what is built. They are things to **write into the plan** while it is still only a plan.

## Is it like Google Drive?

You said you are not building one, so it is only a stress test. Per-person and per-team sharing arrives; deep folders are unclear; share links, sharing outside the organization and "who has access" do not.

## Will the decision layer be capable and professional?

| Question | Verdict | Why |
|---|---|---|
| Is the **design** professional? | **Yes** | One decision point, separate from enforcement; default deny; fail closed; reasons; list filters; extra rules can only narrow. These are the right properties |
| Will it be **capable** after all phases? | **Yes for business applications**; limited for relationship-heavy models | See the table above |
| Is it **proven**? | **No** | One team's tests; open findings; no outside review, penetration test or load measurement |
| Is it **extensible**? | Mostly | The interface can take another engine, but `GET /me` computes permissions by its own route and would need changing too |

**What "professional" still needs, beyond the phases:**

1. Fix the open findings (administrator protection, deny grants, policy reload).
2. A list of hard scenarios, written as tests, that includes the ones in this file.
3. An independent security review and a penetration test before real users.
4. Speed targets and a load test early, not only at phase 17.
5. A way to explain a decision to an administrator, not only in a server log.
6. Fewer places that repeat the combination rule.

## The risk to keep in view

Each phase adds ways to say yes, and each way is a possible leak. Interactions are the danger: a group inside a group, holding a delegated role, at an inherited department, with a condition. The plans require allowed and refused tests per phase; combined cases across phases deserve their own tests.
