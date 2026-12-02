# What Is Built

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md).

## What Kibootia is

A **starter kit** for business web applications. It is not an app for end users yet. It gives you the parts almost every serious app needs (sign-in, users, permissions, audit trail, file uploads) so that you copy it and add your own features.

## The pieces and how they connect

```text
 Browser
    |   holds only an encrypted cookie, never a token
    v
 Next.js server  (frontend/)          "backend-for-frontend": the only thing the browser talks to
    |   adds the user's access token
    v
 Spring Boot API (backend/)           all rules and all permission checks live here
    |            |               |
    v            v               v
  MySQL     S3 object store    Keycloak  (+ its own PostgreSQL)
  app data  uploaded images    passwords, sign-in, accounts

 Optional: Open Policy Agent (extra refusals)   Grafana (traces, metrics)   Mailpit (catches test email)
```

Words used:

| Word | Meaning |
|---|---|
| Authentication | Proving who you are. Done by **Keycloak** |
| Authorization | Deciding what you may do. Done by **Kibootia's own code** |
| Token | A signed, short-lived pass Keycloak gives out after sign-in |
| Module | A folder of code with a fenced-off job. Tests fail if one module reaches into another's insides |
| Tenant | One customer organisation sharing the same installation |

## Status labels used below

- **Tested**: the code exists and automated tests cover it.
- **Built, partial**: it works, with a stated limit.
- **Not built**.

The proof for each capability (which CI run) is kept in [implementation status](../../product/roadmap/implementation-status.md).

## Sign-in and accounts

| What | Status | Notes |
|---|---|---|
| Sign in and out through Keycloak (OpenID Connect with PKCE) | Tested | |
| Session in an encrypted, HttpOnly cookie; tokens refreshed automatically | Tested | Access token 5 minutes, session at most 10 hours, idle 30 minutes |
| Request forgery (CSRF) protection on the web server | Tested | Checks the origin and a custom header |
| **Open self-registration** | Tested | Anyone who can reach the sign-in page can create an account. They get the `user` role once their email is verified |
| Email verification required before doing anything | Tested | |
| Password rules and lock-out after repeated failures | Built | 12 characters minimum; slow-down after 5 failures. Set in `infra/keycloak/base/main.tf` |
| Two-factor sign-in (MFA) | Not built | |
| Sign-out pushed from Keycloak to the app (back-channel logout) | Not built | Needs a server-side session store |

## Users (`identity` module)

| What | Status |
|---|---|
| A profile is created the first time someone signs in | Tested |
| The first administrator is chosen by an email address in settings, only while none exists | Tested |
| Invite by email, send the invitation again | Tested |
| Disable, enable, delete (recoverable), restore, erase for good | Tested |
| A disabled or deleted user is refused on their very next request | Tested |
| Erasing a user also removes their roles, files and notes | Tested |
| Theme preference (system, light, dark) | Tested |
| Profile picture (avatar) | Tested |

## Permissions (`access` module)

Short version here; the full story is in [authorization explained](authorization-explained.md).

| What | Status |
|---|---|
| Roles that an administrator creates and edits while the app runs | Tested |
| Each permission in a role can apply to "every record" or "only their own" | Tested |
| One central place that decides every allow or refuse, with a reason code | Tested |
| Lists show only what you may see (filtered in the database) | Tested for notes |
| "Deny" entries that override allows | Tested; **off by default**; see [findings](findings.md) F2 |
| Optional external policy (Open Policy Agent) that can only refuse | Tested; **off by default**; see [findings](findings.md) F5 |
| Protected administrator role; the last administrator cannot be removed | Tested |
| Teams, departments, sharing one record, time limits | Not built; see [limits](authorization-limits.md) |

## History and troubleshooting (`audit` module)

| What | Status | Notes |
|---|---|---|
| Audit log of administrative changes, written in the same database transaction as the change | Tested | Stores user IDs only, refuses personal data and secrets, kept 365 days |
| Screen to search the audit log | Tested | Reading it is itself recorded in the server log |
| Screen of failed background tasks, with retry | Tested | Failures that gave up are removed after 90 days |

## Files (`files` module, can be switched off)

| What | Status | Notes |
|---|---|---|
| Image upload: JPEG, PNG or WebP up to 5 MB and 40 megapixels | Tested | Type is detected from the content, not the file name |
| Re-encoding that removes hidden data (location, camera) and makes smaller sizes | Tested | |
| Permission checked on every view; the store has no public address | Tested | |
| Clean-up of orphaned and deleted files | Tested | |
| Virus scanning | Not built | There is a plug-in point (`FileInspector`) that does nothing by default |
| Documents other than images | Not built | |

## Example feature (`notes` module, can be deleted)

Notes with create, edit, delete, restore, search, paging, a picture attachment, and screens. It exists so that you have a correct example to copy, in particular for permissions. `scripts/remove-module.mjs notes` removes it.

## Shared plumbing (`platform`)

| What | Status |
|---|---|
| Every API request needs a valid token; nothing is public | Tested |
| Standard error format with stable error codes | Tested |
| Every business table carries a tenant ID | Built, partial: there is only one tenant |
| Edit-conflict detection, soft delete with 30-day retention, nightly clean-up | Tested |
| Background tasks that survive crashes and retry (an "outbox") | Tested |
| Scheduled jobs that run once even with several servers | Tested |
| Limits on sensitive actions (invitations, admin changes, verification mail, uploads) | Built, partial: counted per server, not across servers |
| API description file (`backend/openapi.json`) and a generated typed client | Tested |
| Structured logs, traces, metrics | Built, partial: logs are not sent to Grafana; no dashboards or alerts |

## Screens

| Screen | Who sees it |
|---|---|
| Home, "me" page, profile (picture, theme) | Any signed-in user |
| Notes list and editor | Holders of the notes permissions |
| Admin: users, invite, user detail with actions and roles | Holders of the matching permissions |
| Admin: roles and role editor | `access.roles.view`, editing needs `access.roles.manage` |
| Admin: audit log, failed events | The audit permissions |
| "Account disabled" page, "verify your email" banner | When it applies |

Screens hide buttons you may not use. That is only for convenience: the API refuses anyway.

## Running, testing and shipping

| What | Status |
|---|---|
| Local setup scripts (`pnpm bootstrap`, `pnpm infra:up`, `pnpm dev`) with generated secrets | Built |
| Container images for both applications | Built and scanned in CI; **the web image scan has failed nightly since 2026-11-27** (finding F1) |
| Keycloak configured as code (OpenTofu) | Built |
| CI: backend, frontend, browser tests, image scan, secret scan, CodeQL, "app still works with a module removed", docs check | Built |
| **Production deployment**: reverse proxy, HTTPS, backups, upgrade steps, first release | **Not built** (milestone 6) |
| Load or speed testing | Not built |
| Enforced Content-Security-Policy | Built, partial: report-only until you set `CSP_MODE=enforce` |

## Size

| Part | Files | Lines, roughly |
|---|---|---|
| Backend code | 232 | 13,800 |
| Backend tests | 96 | 12,900 |
| Frontend code (including the generated API types) | 98 | 10,000 |
| Frontend tests | 41 | 4,800 |

About one line of test per line of code. That is unusually good for a project built quickly, and it is why it is reasonable to trust the "Tested" labels.

## Milestones

| Milestones | State |
|---|---|
| 0 to 5: foundations, sign-in, conventions, administration, files, example feature | Built |
| 5.1: hardening | Mostly built |
| 6: production readiness and first release | Not built (only the licence) |
| 7 and 8: authorization contract and grant model | Built |
| 9 to 17: further authorization | Planned only |

## What can be removed

| Switch or script | Effect |
|---|---|
| `KIBOOTIA_FILES_ENABLED=false` | No uploads; the rest works |
| `KIBOOTIA_OBSERVABILITY_ENABLED=false` | No traces or metrics sent |
| `node scripts/remove-module.mjs notes` or `policy` | Deletes the module |

`identity`, `access` and `audit` are core: they cannot be removed.
