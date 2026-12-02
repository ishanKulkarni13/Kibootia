# Audit of Where Authorization Is Going: End State, Multi-Tenancy, OPA and Alternatives

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

## The question

How much authorization is done and how much remains? What is the result when every phase is complete? Can it check whether a given user may do a given action on a given item? Is it flexible enough for multi-tenancy, organizations and teams? Will the layer that decides be capable and professional? Do we use something like Open Policy Agent (OPA), why or why not, and what are the alternatives and the types of authorization?

The owner's aim: **not** a Google Drive clone, but a project **able to handle very complex authorization**. Everything here is judged against that.

It follows the [audit of 2026-11-30](../2026-11-30-2330_main_baseline-authz/README.md) of the same commit, which describes what is built.

## The short answer

| Question | Answer |
|---|---|
| How much is done? | 2 of 11 authorization phases (7 and 8), on top of the earlier base. Of 51 requirements: 5 fully, 21 partly, 24 not started, 1 deferred. **The foundation is built; most of the complex part is not** |
| "May this user do this to this item?" | Yes, that is already the shape of every check. Today it can only answer from "every record" or "your own" |
| After all phases? | Strong for business applications: departments, per-record links, rules, teams, delegation, duty rules, governance, tenants. Of 28 hard scenarios: 15 yes, 5 partly, 3 unclear, 5 no |
| Very complex authorization? | **Largely, with real gaps**: chains of relations, nesting to any depth, settings on rules, one account in several organizations, "who can access this?" |
| Multi-tenancy, organizations, teams? | Not today. Planned (phases 16, 9, 13), but a person can belong to only one organization, and the usual business features are not planned |
| Capable and professional decision layer? | **Design: yes. Proven: not yet** |
| Do we use OPA? | Yes, as an optional brake that can only refuse. **Keep it that way**; do not make it the main engine |
| What kind of authorization is ours? | Today: roles plus ownership. Planned: a mix of scoped roles, direct relationships and developer-written conditions |

## What I recommend

In this order, before writing phase 9:

1. **Fix the open findings** of the previous audit, and get the nightly check green.
2. **Write down the hard cases you want to support** as target scenarios. Use the table in [end state](end-state.md).
3. **Settle three design choices while they are cheap:** chains of relations; containers nested to any depth; one person in several organizations.
4. **Run the engine measurement** the project already owes ([ADR 0056](../../decisions/0056-authorization-evaluation-engine.md)), with harder scenarios than planned: deep departments, a chain rule, a per-person limit, two tenants, 100,000 records. Run the PostgreSQL evaluation with it.
5. **Then build 9, 10 and 11**, with tenant isolation foundations pulled early.

Why this order: choices 3 and 4 decide the shape of the tables and queries that phases 9 to 15 are built on.

**This audit decides nothing.** Each choice becomes real through a decision record.

## Files in this audit

Read in this order.

| File | What it answers |
|---|---|
| [progress-and-remaining.md](progress-and-remaining.md) | Done and remaining, phase by phase |
| [end-state.md](end-state.md) | What you have when all phases are complete; 28 hard scenarios; the decision layer |
| [authorization-types.md](authorization-types.md) | Every type of authorization, pros and cons, and where Kibootia sits |
| [multi-tenancy.md](multi-tenancy.md) | Tenants, organizations, departments, teams, and what is missing |
| [opa-explained.md](opa-explained.md) | OPA from zero, how we use it, why and why not |
| [alternatives-explained.md](alternatives-explained.md) | Each tool, the same rule in each, and what to choose |

## What was looked at

Branch `main`, commit `96d1ca9`, 2026-12-02: the authorization roadmap, milestones 6 and 8 to 17, the authorization requirements with their traceability and gap analysis, decision records 0027, 0028, 0054, 0055, 0056, 0062, 0066 and 0069, the decision point and its interfaces, the OPA adapter, policy files and recipe, and the tenancy code.

## Findings

No new defect in the code was looked for or found. These are gaps and risks in the **plan**.

| # | Finding | Severity | How sure | Suggested fix |
|---|---|---|---|---|
| P1 | No phase plan describes following chains of relations, which very complex authorization needs | High for the stated aim | Read | Decide before phase 9 |
| P2 | A person can belong to one tenant only, and no phase changes that | High if sold to businesses | Read | Decide the membership model now |
| P3 | Nesting to any depth, stopping inheritance and deny at a department are not described | Medium | Read | Settle in the phase 9 design |
| P4 | Conditions have no settings an administrator can change | Medium | Read | Settle in the phase 11 design |
| P5 | The engine measurement was due in phase 7 and has not run | Medium | Read | Run it, with harder scenarios |
| P6 | Multi-tenancy is nearly last, while the phases before it add tables that make a database change dearer | Medium | Inferred | Pull foundations early |
| P7 | No speed measurement is planned as a target until phase 17 | Low now | Read | Set targets with the measurement |

## How it was checked

| Check | Result |
|---|---|
| Reading the plans, requirements, decisions and code named above | Basis of this audit |
| Requirement counts taken from the traceability table by script | 5 full, 21 partly, 24 none, 1 deferred |
| CI history (`gh run list`, `gh run view`) | Nightly run of 2026-12-01 (46726873964) failed in the image scan; the other jobs that ran passed, including the OPA policy tests |
| Product documentation and web search | Listed under Sources in the files that use them |

## What was not checked

- **No product was installed or run**, and no benchmark was made.
- The Rego and other policy examples were **not run**: Docker was not running on this machine. Only the shipped policy is covered, by CI.
- No tests of Kibootia were run; the code is unchanged since the previous audit, which ran them.
- Statements about phases 9 to 17 are about **plans**. Their designs may change.
- Some external pages were read only as search results; each file says which.
