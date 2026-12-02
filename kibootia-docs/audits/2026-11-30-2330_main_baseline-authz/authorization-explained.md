# Authorization Explained: Our Approach

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). Next: [limits and flexibility](authorization-limits.md), [comparison](authorization-compared.md).

## In one paragraph

Kibootia uses **role-based access control** (people get roles, roles carry permissions), with one addition: every permission in a role says **how far it reaches**, either "every record" or "only records you own". All decisions go through **one central decision point** written in Java inside the application, reading roles from the application's own database. Anything not explicitly allowed is refused. An optional external policy can take access away, never add it.

In industry terms: **RBAC with a small piece of relationship-based access control (ownership), an in-process policy decision point, and optional policy-as-code guardrails.**

## The building blocks

| Block | What it is | Example | Who defines it |
|---|---|---|---|
| **Permission** (action) | One thing that can be done, named `module.resource.action` | `notes.notes.update` | Developers, in code |
| **Resource type** | A kind of record, with the relations a person can have to one | `notes.note`, relation `owner` | Developers, in code |
| **Grant** | Permission + reach + effect | `notes.notes.update`, `relation:owner`, `ALLOW` | Administrators, at runtime |
| **Role** | A named set of grants | "Editor" | Administrators, at runtime |
| **Assignment** | This person holds this role | Alice holds "Editor" | Administrators, at runtime |
| **Principal** | Who is acting: a signed-in user, or the system (jobs) | Alice | |
| **Decision** | Allow or refuse, plus a reason code and what decided it | refused, `authorization.out_of_reach` | The decision point |

```text
 Alice ──assignment──> Role "User"   ──grant──> notes.notes.view    reach: only own
                                     ──grant──> notes.notes.update  reach: only own
       ──assignment──> Role "Editor" ──grant──> notes.notes.view    reach: every record

 Result: Alice can READ every note, but CHANGE only her own. Roles add up.
```

### Two kinds of permission

- **On the collection**: no particular record. "Create a note", "invite a user". Reach is always "every record".
- **On a record**: one specific record. "Update this note". Can be granted for every record or only your own.

### Where it is stored (MySQL)

| Table | Holds |
|---|---|
| `role` | Name, description, whether it is built in |
| `role_grant` | Role, action, reach (`all` or `relation:owner`), effect (`ALLOW` or `DENY`) |
| `role_assignment` | Tenant, user, role, when, by whom |
| `role_permission_seed` | Remembers what the `user` role was already offered, so your removals stay removed |
| `role_permission` | Old format, converted at startup |

Permission names themselves are **not** stored as a list; they come from the code. A stored grant for a permission that no longer exists is ignored.

Keycloak holds **no** permissions. Its token only says who you are.

## One request, step by step

Alice (a normal user) tries to edit a note that Bob owns.

```text
1. Browser        sends PUT /api/v1/notes/{id} with her session cookie
2. Next.js        checks the request really came from the app, opens the cookie,
                  attaches her access token
3. API: token     signature? issuer? not expired? meant for this API? a person, not a machine?
                  No -> 401
4. API: tenant    which tenant is this request in?
5. API: gate      is Alice's account active? Disabled or deleted -> 403
6. Use case       loads the note, asks: may Alice VIEW it?
7. Decision point reads Alice's grants from the database (one query)
                  she holds view "only own"; Bob owns it -> out of reach
8. Answer         404 "There is no note with that ID"
9. Record         the refusal is logged with its reason and counted in a metric
```

The checks are on the **use case** (the business operation), not on the web address. So they also apply when code other than a web request calls the operation.

### Why 404 and not 403

| Situation | Answer |
|---|---|
| You hold no grant at all for this action | 403 "not allowed", decided before anything is read |
| You hold it, but not for this record | 404 "not found" |
| The record does not exist | 404 "not found" |

The last two look identical, so nobody can probe which IDs exist.

## The decision rule, in order

The whole rule is in `access/domain/DefaultDecisionPoint.java`, about 190 lines.

| Step | Question | If so |
|---|---|---|
| 1 | Is the action declared in code? If not | Error (a programming mistake) |
| 2 | Is the actor the system (a scheduled job or background handler)? | Allow |
| 3 | Has the user not verified their email? | Refuse (`email_not_verified`) |
| 4 | Does any role carry a **deny** for this action? | Refuse (`denied_by_grant`) |
| 5 | Is there no allow at all? | Refuse (`no_grant`) |
| 6 | Is the record in another tenant? | Refuse (`other_tenant`) |
| 7 | Does no grant reach this record? | Refuse (`out_of_reach`) |
| 8 | Does an extra rule object (a module rule or the external policy)? | Refuse (`refused_by_rule`) |
| 9 | Did a rule crash? | Refuse (`evaluation_error`) |
| 10 | Otherwise | Allow (`granted`) |

Three properties that matter:

- **Default deny.** Silence means no. With no decision point at all, everything is refused.
- **Fail closed.** If something breaks while deciding, the answer is no.
- **Extra rules can only narrow.** Nothing outside roles can give access.

## Lists

You cannot check a million rows one by one. So for a list the decision point returns a **filter**, which becomes part of the database query:

| Filter | Query does |
|---|---|
| Nothing | Refuses the list with 403 |
| Everything | All rows of the tenant |
| Related to you (`owner`) | `where owner_id = you` |

A store that receives a filter it does not understand **raises an error instead of showing everything**.

## What is allowed today

### Built-in roles

| Role | Holds | Can it be changed? |
|---|---|---|
| **Administrator** | Every permission, every record (except the system-only ones) | No. It is completed automatically when a new permission appears |
| **User** (everyone gets it) | Create notes; view, change and delete **own** notes | Its grants can be edited; it cannot be renamed or deleted |

Users can always see their own profile and change their own avatar and theme (once verified) without any role. By default a normal user **cannot see other users**.

### All permissions

"Sensitive" means allowed uses are logged too, not only refusals. "System only" means no person can ever hold it.

| Permission | Lets you | Notes |
|---|---|---|
| `access.roles.view` | See roles and who holds them | |
| `access.roles.manage` | Create, change, delete roles | Sensitive |
| `access.roles.assign` | Give and take roles | Sensitive |
| `access.roles.purge` | Remove old deleted roles | System only |
| `identity.profiles.view` | See other users | |
| `identity.users.invite` | Invite people | |
| `identity.users.disable` | Disable and enable accounts | |
| `identity.users.delete` | Delete accounts | Sensitive |
| `identity.users.restore` | Restore deleted accounts | |
| `identity.users.erase` | Erase for good | Sensitive |
| `identity.users.purge` | Erase accounts past retention | System only |
| `audit.entries.view` | Read the audit log | Sensitive |
| `audit.entries.purge` | Remove old entries | System only |
| `audit.failed-events.view` | See failed background tasks | |
| `audit.failed-events.retry` | Retry one | Sensitive |
| `audit.failed-events.purge` | Remove old failed tasks | System only |
| `notes.notes.create` | Create notes | In the `user` role |
| `notes.notes.view` | View a note | Per record; `user` role: own |
| `notes.notes.update` | Change a note | Per record; `user` role: own |
| `notes.notes.delete` | Delete a note | Per record; `user` role: own |
| `notes.notes.restore` | See and restore **anyone's** deleted notes | |
| `notes.notes.purge` | Remove old deleted notes | System only |
| `files.files.purge`, `files.files.reconcile` | File clean-up | System only |

### Every API call and what it needs

| Call | Needs |
|---|---|
| `GET /me` | Signed in (works before email verification) |
| `PUT /me/preferences`, `PUT` and `DELETE /me/avatar` | Signed in and verified |
| `POST /me/verification-email` | Signed in |
| `GET /users/{id}/avatar` | Your own, or `identity.profiles.view` |
| `GET /users`, `GET /users/{id}` | `identity.profiles.view` |
| `POST /users` | `identity.users.invite`; plus `access.roles.assign` if roles are given |
| `POST /users/{id}/invitation` | `identity.users.invite` |
| `POST /users/{id}/disable`, `/enable` | `identity.users.disable` |
| `DELETE /users/{id}` | `identity.users.delete` |
| `POST /users/{id}/restore` | `identity.users.restore` |
| `POST /users/{id}/erase` | `identity.users.erase` |
| `GET /users/{id}/roles`, `GET /roles`, `GET /roles/{id}`, `GET /permissions` | `access.roles.view` |
| `PUT /users/{id}/roles` | `access.roles.assign` |
| `POST /roles`, `PUT` and `DELETE /roles/{id}` | `access.roles.manage` |
| `GET /audit-entries` | `audit.entries.view` |
| `GET /failed-events`, `POST /failed-events/{id}/retry` | `audit.failed-events.view`, `.retry` |
| `GET /notes` | `notes.notes.view` (result filtered); deleted ones need `notes.notes.restore` |
| `POST /notes` | `notes.notes.create` |
| `GET /notes/{id}` and its picture | `notes.notes.view` on that note |
| `PUT`, `DELETE /notes/{id}` and picture changes | `view` plus `update` or `delete` on that note |
| `POST /notes/{id}/restore` | `notes.notes.restore` |

All paths start with `/api/v1`.

## Safeguards against giving yourself more power

| Safeguard | Present |
|---|---|
| You can only put into a role what you hold yourself, no further than your own reach | Yes |
| You can only assign a role whose **allow** grants you hold | Yes |
| Only an administrator can give the administrator role | Yes |
| The last administrator who can sign in cannot be removed, disabled or deleted, even by two people at once | Yes |
| Nobody can disable or delete their own account | Yes |
| The administrator role cannot be edited; roles in use cannot be deleted | Yes |
| Every role and assignment change is audited | Yes |
| An administrator is protected from **non-administrators** acting on them | **No**, see [findings](findings.md) F3 and F4 |
| The same "you must hold it" rule for **deny** grants | **No**, see F2 |

## How a developer protects a new feature

Say you add "invoices". `notes` is the model to copy.

**1. Declare the permissions and the resource type.**

```java
Permission.onCollection("billing.invoices.create", "Create invoices");
Permission.onRecord("billing.invoices.update", "billing.invoice", "Change invoices");
ResourceType.of("billing.invoice", "An invoice", ResourceRef.OWNER);
```

**2. Let the record describe itself.**

```java
public ResourceRef resourceRef() {
    return ResourceRef.of("billing.invoice", id, tenantId).ownedBy(ownerId);
}
```

**3. Check in the business operation.**

```java
@RequiresPermission("billing.invoices.create")          // no record involved
public Invoice create(NewInvoice invoice) { ... }

public Invoice update(UUID id, InvoiceChanges changes) {
    Invoice current = authorization.requireVisible("billing.invoices.view", store.find(id), notFound);
    authorization.require("billing.invoices.update", current);   // pass the record
    ...
}
```

**4. Filter lists** with `authorization.requireFilter(...)` and apply it in the query.

The new permissions then appear in the role editor by themselves. **No screen or database change is needed for permissions.**

> Always pass the record to `require` for a per-record action. `require("billing.invoices.update")` without it succeeds for someone allowed only their own invoices. See [findings](findings.md) F6.

### What stops a developer from forgetting

| Guard | Catches |
|---|---|
| Build test (ArchUnit rule 7) | A public business operation with no check and no written reason |
| Startup check | A misspelled permission; `@RequiresPermission` on a per-record action; an undeclared resource type |
| Build test (rule 14) | Hand-written database queries that forget the tenant |
| Removable-module tests in CI | A module that cannot actually be removed |

Limit: rule 7 only sees a direct call. A check hidden inside a helper is not seen, and any direct call counts as a check, even a weak one.

## Jobs and background work

Scheduled clean-ups and background handlers have no signed-in user. They run as **system**, which is allowed everything in its tenant. Each use records why. This is simple and it is also the broadest power in the app; narrower service identities are planned (milestone 12).

## Freshness

Nothing is cached. Every decision reads the database, so removing a role works **on the very next request**, on any number of servers. The cost is a database query per decision.

## Where to read the code

All under `backend/src/main/java/com/kibootia/backend/`.

| File or folder | What |
|---|---|
| `platform/authorization/Authorization.java` | What every feature calls |
| `access/domain/DefaultDecisionPoint.java` | The rule |
| `access/domain/PermissionRegistry.java` | Startup checks of declarations |
| `access/persistence/StoredPermissionSource.java` | The query that loads a user's grants |
| `access/application/RoleService.java`, `RoleAssignmentService.java` | Role editing, assigning, safeguards |
| `identity/application/ProfileGate.java` | Refuses disabled and deleted users |
| `platform/security/SecurityConfiguration.java` | Token checks |
| `notes/application/NoteService.java` | The worked example |
| `policy/opa/OpaGuardrail.java` | The optional external policy |

Decisions behind it: [0027](../../decisions/0027-central-authorization-decision-point.md), [0044](../../decisions/0044-authorization-enforcement-conventions.md), [0054](../../decisions/0054-authorization-domain-model.md), [0055](../../decisions/0055-authorization-decision-contract.md), [0066](../../decisions/0066-opa-as-a-narrowing-guardrail.md).
