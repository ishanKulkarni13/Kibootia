# How Much Authorization Is Done, and What Remains

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). Next: [the end state](end-state.md). A "phase" here is one milestone of the authorization roadmap. Read from the roadmap, the milestone files and the traceability table.

## The picture

```text
Base built earlier (milestones 2, 3)   roles, ownership, user administration, audit    DONE
Phase 7   decision contract and reasons                                                DONE
Phase 8   grants with a reach                                                          DONE
Phase 9   departments, projects, time limits                                           not started
Phase 10  relations on single records                                                  not started
Phase 11  conditions, hidden fields, export, bulk                                      not started
Phase 12  machine identities                                                           not started
Phase 13  groups                                                                       not started
Phase 14  delegation, separation of duties                                             not started
Phase 15  governance                                                                   not started
Phase 16  multi-tenancy                                                                not started
Phase 17  speed targets, cache only if needed                                          not started
```

## Counted two ways

**By phases:** 2 of the 11 authorization phases are built; 9 remain. The roadmap says phases 8, 9, 10 and 15 are each about as large as the biggest thing built before them. One of those four (8) is done and three remain.

**By requirements** (the project's own list of 51):

| Fully met | Partly | Not started | Deferred |
|---|---|---|---|
| 5 | 21 | 24 | 1 |

No percentage is given on purpose. "Partly" ranges from nearly done to barely begun, and phases differ in size, so any single number would mislead. The plain statement is: **the foundation is built; most of what makes authorization "complex" is not.**

## What is finished

| Done | Meaning |
|---|---|
| One decision point | Every protected operation asks one place |
| Default deny, fail closed | Silence or error means no |
| Reasons | Each refusal records why |
| Roles edited at runtime | With safeguards against giving yourself more |
| Reach "all" or "own" | Per permission in a role |
| List filtering in the database | For those two reaches |
| Immediate removal | No cache |
| Optional outside brake | Open Policy Agent, off by default |
| Build checks | A forgotten check fails the build |

Open problems in what is finished: findings F2 to F5 of the audit of 2026-11-30 (administrator protection, deny grants, policy reload). **No code has changed since**, so they are still open.

## What remains, phase by phase

The last column counts requirements that this phase would close: not started + partly built. Requirements that need several phases are listed after the table.

| Phase | In plain words | You can then say | Needs first | Not started + partly |
|---|---|---|---|---|
| 9 Scoped assignments | Departments, projects; a role "at" one of them; start and end dates; inheritance down the tree | "Asha is approver of the Science faculty until June" | 8, and the engine measurement | 5 + 2 |
| 10 Relationships | Named links to one record; per-record audit history; transfer of ownership | "Only the requested reviewer may reject this ticket" | 8 | 3 + 2 |
| 11 Conditions and data operations | Rules on a record's state or kind; hidden fields; bulk, export, print | "Only while it is a draft"; "no salary column" | 9, 10 | 5 + 3 |
| 12 Service principals | Programs get their own limited identity; the all-powerful job identity goes away | "The import job may only create invoices" | 8 | 1 + 1 |
| 13 Groups | Roles for teams; teams inside teams; sync from the sign-in server | "The sales team may edit these" | 9, 12 | 1 + 0 |
| 14 Delegation and duties | Acting for someone; forbidding combinations | "Cover for me next week"; "you cannot approve your own" | 9, 10 | 5 + 0 |
| 15 Governance | Draft and publish roles; bundles; second approval; stored decision log; limited administrators | "Changing admin rights needs two people" | 11, 13, 14 | 2 + 4 |
| 16 Multi-tenancy | Many organizations in one installation | "Acme never sees Globex" | 15, and the database question | 0 + 1 |
| 17 Speed | Measured targets; a cache only if missed | "A decision takes under X ms" | 9, 10 at least | 1 + 0 |

**Needs several phases:** AUTH-001, 003, 016, 018, 028 and 036 (1 not started, 5 partly). **Grows with every phase:** AUTH-037, 040 and 050 (3 partly). With the phase rows these add up to 24 not started and 21 partly.

## Also not done, outside authorization

| Item | Why it matters here |
|---|---|
| Milestone 6: production deployment and first release | Nothing can serve real users yet |
| The nightly check on `main` | Still failing: the run of 2026-12-01 (46726873964) failed in the container image scan; the other jobs that ran passed |
| The engine measurement (OQ-84) | Meant to run during phase 7; required before phase 9; not run |

## Can you stop part way?

**Yes.** The roadmap requires every phase to leave a working application, and everything beyond today's behaviour to be switchable off.

| Stop after | You have |
|---|---|
| 8 (now) | Roles and own records |
| 9 | Departments and time limits |
| 11 | Everything the project's two reference applications asked for |
| 14 | Delegation, duties, teams, machine identities |
| 16 | All of it, for many organizations |

## Order matters for your aim

Two things in the current order are worth a second look, because you want very complex authorization:

- **Multi-tenancy comes nearly last**: phase 16, after governance, with only the speed phase after it. Its foundations are cheaper to settle early: see [multi-tenancy](multi-tenancy.md).
- **Phase 12 can move earlier.** The roadmap says it depends only on phase 8, and it removes the broadest power in the application.
