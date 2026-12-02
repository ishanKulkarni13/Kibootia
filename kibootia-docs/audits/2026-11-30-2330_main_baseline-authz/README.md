# Audit of Kibootia: What Is Built, and Authorization in Depth

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

## The question

What has been implemented? How does authorization work here, how far does it go, how flexible is it, and how does it compare with other approaches? Written for someone who does not know its insides.

## The short answer

**What you have.** A well-built starter kit for business web apps: sign-in, user management, roles and permissions, an audit log, image uploads, background tasks, and one small example feature. It has an unusual amount of testing, and the tests pass. It is **not yet deployable to real users**: there is no production setup, HTTPS front or backup plan.

**Authorization.** People get **roles**; each permission in a role applies to **every record** or **only your own**. One central piece of code decides every request, refuses by default, and records why. Administrators change roles while the app runs. This is **good at what it covers, and it covers the basics**: it cannot yet say "manager of department A", share one record, give temporary access, or let another program sign in. Of the 51 authorization requirements the project set itself, 5 are fully met, 21 partly, 24 not started and 1 deferred.

**Compared with the industry.** It is ordinary role-based access control plus ownership, decided inside your own app. That is a sensible and common choice at this size. Dedicated engines (OpenFGA, SpiceDB, Cerbos, OPA) go much further, at the price of another service to run.

**What needs attention.**

| | Problem | Severity |
|---|---|---|
| F1 | The nightly check on `main` has been red for four days: known vulnerabilities in the web app's container image | High priority |
| F2 | With the optional "deny" feature on, a non-administrator can lock the administrator out of role management. **Keep it off** | High, only when on |
| F3 | Someone who may merely assign roles can remove other administrators | Medium |
| F4 | Someone who may merely disable users can disable administrators | Medium |
| F5 | With the optional external policy, editing its files has no effect until a restart, though the file says it does | Medium, only when on |
| F6 to F8 | A developer trap, a possible timing bug, outdated documents | Low |

Details and suggested fixes are in [findings](findings.md). **Nothing was fixed**: this audit changed documents only.

## Can you trust it?

| Question | Answer |
|---|---|
| Is the code real and working? | Yes, as far as its tests reach: all passed in this audit |
| Is the authorization design sound? | Yes at its core. The weak spots are at the edges: rules about administrators, deny grants and the external policy |
| Is it secure enough for real users? | Not shown. No penetration test, no production setup, and F1 to F5 are open |
| Can you build your app on it? | Yes, if your permission rules are "roles plus own records". Check [limits](authorization-limits.md) first |

## Files in this audit

Read them in this order.

| File | What it answers |
|---|---|
| [whats-built.md](whats-built.md) | Everything implemented, and what is not |
| [authorization-explained.md](authorization-explained.md) | Our approach, one request traced step by step, every permission and who needs it |
| [authorization-limits.md](authorization-limits.md) | "Can it do X?", how flexible it is, what each change would cost |
| [authorization-compared.md](authorization-compared.md) | Ours against the other ways of doing this |
| [findings.md](findings.md) | Problems found, how sure, how to fix |

## What was looked at

Branch `main`, commit `96d1ca9`, 2026-11-30: the backend, frontend, Keycloak configuration, policy files, scripts, CI workflows and the documentation.

**Depth.** Read closely: authorization, roles, user administration, token checks, tenancy, the notes and policy modules, database migrations of permissions. Read less closely: files and image processing, Keycloak adapter, events and jobs, error handling, sign-in code and screens. Not read line by line: most tests, interface components, most of the older decision records.

## How it was checked

| Check | Result |
|---|---|
| Full backend build and tests, on a copy outside the repository | 187 fast and 321 integration tests, no failures |
| Frontend unit tests, type check, lint | 294 tests passed; type check and lint clean |
| Policy tests (`opa test`) | 4 of 4 passed |
| Documentation check | Passed |
| Eight temporary tests written to confirm suspected problems (4 against a real database, 4 without one) | All eight behaviours occurred. The tests are not in the repository |
| A throwaway Open Policy Agent container with edited policy data | The edit was ignored until restart (F5) |
| CI history (`gh run list`) | Nightly red since 2026-11-27, image scan only |
| Product comparison | Official pages and web search; no product was installed |

## What was not checked

- No penetration test or fuzzing.
- No load or speed test.
- The browser end-to-end tests were not run here (they passed in the nightly CI run of 2026-11-30).
- The screens were not clicked through by hand.
- Production deployment does not exist, so it could not be checked.
- Dependency vulnerabilities beyond what CI reports.
- Whether the image vulnerabilities of F1 are exploitable in this app.

## What to do next

1. Fix F1.
2. Decide the rule for who may act on an administrator, then fix F3 and F4.
3. Leave deny grants off until F2 is fixed. If you use the external policy, restart it after editing its files (F5).
4. Before more authorization work, write down the permission rules of the first real app you will build. They decide which roadmap milestone, if any, you need next.

Where to read about the current state after today: [implementation status](../../product/roadmap/implementation-status.md).
