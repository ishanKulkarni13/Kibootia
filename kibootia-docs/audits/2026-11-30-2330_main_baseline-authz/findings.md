# Findings

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). **Nothing here has been fixed.** Fixes are suggestions.

"How sure": **Run** means a test or command showed it during this audit; **Read** means read in the code; **Inferred** means reasoned and not tested.

## Summary

| # | Finding | Severity | Applies when | How sure |
|---|---|---|---|---|
| F1 | The nightly check on `main` has been failing since 2026-11-27 | High priority | Now | Run |
| F2 | Deny grants can be misused, up to locking every administrator out of role management | High | Only with deny grants (off by default) | Run |
| F3 | A non-administrator who may assign roles can take the administrator role away | Medium | Someone is given `access.roles.assign` | Run |
| F4 | A non-administrator who may disable or delete users can do it to administrators | Medium | Someone is given those permissions | Run for disable; Read for the rest |
| F5 | Editing the external policy's files does not take effect until it is restarted, although the file says it does | Medium | Only with the Open Policy Agent guardrail (off by default) | Run |
| F6 | A permission check written without the record is too generous | Low (a trap, no current bug) | A developer writes it | Run |
| F7 | Deleting a role while it is being assigned may break the clean-up job | Low | Rare timing | Inferred |
| F8 | Some documents disagree with each other or with the code | Low | Now | Read |

With the default settings and only the built-in roles, F2 to F4 cannot happen: normal users hold none of the permissions involved. They matter as soon as you create roles such as "support staff" or "user manager".

## F1 The nightly check is failing

**What.** The scheduled CI run on `main` passed on 2026-11-26 and has failed on 2026-11-27, 28, 29 and 30 (run 46412618280 is the latest). All four fail in one job, "Build and scan container images". All other jobs in the latest run passed, including the browser tests.

**Detail.** The scanner (Trivy) reports 6 high-severity vulnerabilities in the operating system packages of the web application's image (Debian 12, from `node:24-slim`): the `pam`, `zstd` and `zlib` packages, for example CVE-2025-6020. Fixed package versions exist. The backend image passed. Whether any of them can actually be exploited in this application was not assessed.

**Why it matters.** A release would ship known holes, and a check that is always red stops being read.

**Contributing.** Nothing updates dependencies automatically: no pull request from Renovate exists in the repository, and the dependency review is skipped because GitHub's dependency graph is off ([ADR 0061](../../decisions/0061-ci-quality-and-supply-chain-gates.md)).

**Suggested fix.** Update the packages in the runtime stage of `frontend/Dockerfile`, or move to a newer base image once it carries the fixes. Then check that the Renovate app is installed.

## F2 Deny grants are not protected like allow grants

Only when deny grants are switched on (`kibootia.access.deny-grants-enabled=true`), or roles with denies are left from when they were.

**What.** The "you must hold it yourself" rule is applied when you **add an allow**. It is not applied to the other ways of changing someone's access with a deny:

| Behaviour shown | Test |
|---|---|
| A person who is **not** an administrator (holding only role view, manage and assign) creates a role that denies role management and assigns it to the only administrator. The administrator is then refused when changing roles, creating a role, and deleting the offending role | Run, real database |
| A person with only role view and assign gives the administrator a deny role for an action that person does not hold | Run, real database |
| A restricted person who may assign roles removes the restricting role from themselves and regains the access | Run, real database |
| A role editor removes a deny from a role without holding the action | Run, unit level |

**Why.** `RoleAssignmentService.requireHoldsWhatTheyGive` looks only at allow grants. Removing a role asks for nothing. `RoleService.update` checks added grants, not removed ones. The last-administrator safeguard counts who **holds** the administrator role, not who can still **act** as one.

**Worst case.** If the person who did it loses access or will not undo it, nobody can change roles. Switching deny grants off does not help, because existing denies keep applying. Recovery would need editing the database (Inferred).

**Earlier assumption that does not hold.** Open question OQ-92 recommends not guarding removal because "removal reduces access". Removing a **deny** increases it.

**Also note.** The [authorization spec](../../architecture/identity/authorization.md) says whoever assigns a role must hold every grant it carries. The code checks allow grants only.

**Suggested fix.** Require the caller to hold the action when assigning or removing a role that denies it, and when removing a deny from a role. Do not let a deny take role management away from administrators. Add tests for each. **Until then, leave deny grants off.**

## F3 The administrator role can be taken away by a non-administrator

**What.** Giving the administrator role requires being an administrator. **Taking it away** requires only `access.roles.assign`. A person with role view and assign removed it from a second administrator, who was then refused. (Run, real database.) The last administrator is still protected.

**Why it matters.** "May assign roles" sounds like a helpdesk permission. It can demote every administrator but one.

**Related.** OQ-92 raises removal in general and says the last-administrator rule is enough.

**Suggested fix.** In `RoleAssignmentService.replaceRolesOfUser`, require an administrator for removing the administrator role as well as for adding it.

## F4 User management ignores how powerful the target is

**What.** `UserAdministration` checks the caller's permission and the last-administrator rule, never whether the target is an administrator. A holder of `identity.users.disable` can disable an administrator: the project's own test `UserAdministrationIT.lastAdministrator` expects exactly that to succeed, and it passed in this audit. By the same code, delete, enable, restore and erase have no such check either (Read).

**Why it matters.** A "user manager" role can shut administrators out, or bring a disabled (perhaps compromised) administrator back.

**Not found** recorded as an accepted risk in the documents searched; the passing test suggests the behaviour is deliberate for the narrower rule "only the last one is protected".

**Suggested fix.** Decide whether this is wanted. If not, require the caller to be an administrator for any of these actions on an administrator.

## F5 Editing the policy files does nothing until a restart

Only with the Open Policy Agent guardrail switched on.

**What.** `infra/opa/guardrails.rego` says: change the data or the file while OPA runs, and the next request sees the change. The service in `compose.yaml` starts OPA **without** the `--watch` flag, so it reads the files once.

**Shown (Run).** A throwaway OPA container, same version and same start command, with a copy of the files: `data.json` was edited to freeze `identity.users.erase`. About 12 seconds later OPA still raised no objection. After a restart it did.

**Why it matters.** A change freeze or a blocked account added by editing the file looks done and is not.

**What does work.** The [recipe](../../recipes/enable-opa-guardrails.md) changes data through OPA's API (`PUT /v1/data/...`), which is a different route and was not tested here. Such changes live in OPA's memory (Inferred: they would be lost on restart).

**Suggested fix.** Either add `--watch` to the command in `compose.yaml` and test it, or correct the comment to say that OPA must be restarted.

## F6 A check without the record passes too easily

**What.** For a per-record permission, `authorization.require("widgets.widgets.update")` with no record succeeds for someone allowed only their own records, although the same person is refused for another person's record. (Run, unit level.)

**Current exposure.** None found: the calls of this form in the code are for permissions that have no record. Startup refuses the annotation form (`@RequiresPermission`) for per-record permissions, but not the method call.

**Suggested fix.** Make `require(String)` raise an error for a per-record permission, and give "holds it for some records" its own clearly named method.

## F7 Possible timing problem between deleting and assigning a role

**What (Inferred).** Deleting a role first checks that nobody holds it, then marks it deleted. Nothing locks it in between, so an assignment made at the same moment would survive. It grants nothing, but the database rule that protects assignments could then make the 30-day clean-up of deleted roles fail, and saving that user's roles could be refused.

**Suggested fix.** Lock the role row in both operations, and write a test that does both at once.

## F8 Documents that are out of step

| Where | Says | Actually |
|---|---|---|
| `product/requirements/authorization/summary.md` | 4 requirements fully met, 25 not at all | `traceability.md` has 5 full, 24 none, 1 future |
| Same file | ADR 0053 is a draft | Accepted |
| `administration-audit-and-governance.md`, note under AUTH-028 | Role assignment only checks `access.roles.assign` | Fixed since |
| `implementation-status.md`, first table | Input validation unused; no generated API client; 13 tests | All outdated |
| `FilesPermissions.java`, code comment | The administrator role holds the file clean-up permissions | System only, nobody holds them |
| `architecture/identity/authorization.md` | Assigning requires holding every grant | Allow grants only (F2) |

## Choices you should know you have made

Not defects. Each is deliberate or documented, and worth a conscious yes.

| Choice | Meaning |
|---|---|
| Open self-registration | Strangers can create accounts and notes once their email is verified. To change: `registration_allowed` in `infra/keycloak/base/main.tf` |
| No two-factor sign-in | Includes administrators |
| Content-Security-Policy is report-only | The browser protection is not yet enforced |
| Background jobs run as an all-powerful "system" | A bug in a job is not contained by permissions |
| Rate limits are per server | Weaker with several servers |
| One tenant | Do not store two customers' data in one installation |
| Not deployable yet | No HTTPS front, backups or release steps (milestone 6) |
| The engine choice is unconfirmed | The planned comparison with OpenFGA and Cerbos was not run |

## Suggested order

1. F1: small, and gets the checks green again.
2. F3 and F4: decide the intended rule once, then fix both together.
3. F2: before anyone switches deny grants on.
4. F5 before relying on the guardrail for anything urgent.
5. F6, F8, then F7.
