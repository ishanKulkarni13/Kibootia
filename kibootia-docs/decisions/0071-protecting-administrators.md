# 0071 Protecting administrators; taking away is checked like giving

- **Type:** adr
- **Module:** platform
- **Status:** accepted
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** built; `AdministratorProtectionIT`. The CI run is in [implementation status](../product/roadmap/implementation-status.md).

## Context

The audit of 2026-11-30 showed three ways to act against administrators without being one:

- with deny grants on, a person holding only role management and assignment could lock the only administrator out of role management (F2);
- anyone with `access.roles.assign` could take the administrator role from a second administrator (F3);
- anyone with `identity.users.disable`, `delete`, `restore` or `erase` could do that to an administrator (F4).

The rule "you can only give what you hold" applied to giving an allow, not to taking anything away, nor to imposing or lifting a deny. OQ-92 had recommended not checking removal, on the ground that removal reduces access; removing a deny increases it.

## Decision

Decided by the owner on 2026-12-02.

1. **Only an administrator acts on an administrator.** Changing an administrator's roles, giving or taking the administrator role, and disabling, enabling, deleting, restoring or erasing an administrator need the caller to hold the administrator role. A permission is not enough.
2. **Taking away is checked like giving.** Taking a role from someone, or a grant out of a role, needs what giving it would need. An administrator may always take away.
3. **A deny is held like an allow.** A deny reaches every record, so adding it, assigning a role that carries it, or lifting it needs the action for every record.
4. **A deny cannot lock administrators out.** Actions needed to repair who may do what (`access.roles.view`, `manage` and `assign`, `identity.profiles.view` and every `identity.users` action) are marked in their declaration; a deny of them is ignored for a holder of the administrator role. For everyone else it still decides.
5. **A deny added to a role an administrator holds** (the `user` role included) needs an administrator.

In [milestone 9](../product/roadmap/milestone-9-scoped-assignments.md), where assignments get a place, point 1 becomes: an administrator at that place or above.

## Alternatives considered

| Alternative | Why not chosen |
|---|---|
| "Act only on someone no stronger than you" (the target's access must lie within the caller's) | More general, but costly to compute once assignments have places, and hard to explain when it refuses |
| Refuse denies of administration actions altogether | Stops an organization restricting a non-administrator's administration rights, which is legitimate |
| Guard only the deny grants | Leaves F3 and F4 open |

## Consequences

- A "user manager" or "helpdesk" role can no longer act against administrators. If such a person must, make them an administrator.
- Someone holding an action only for their own records can no longer deny it to others.
- The administrator role is the one place where holding a role, not a permission, matters. Milestone 15's administrator hierarchy may replace this with permissions.
- Stored data does not change.

## Status

accepted.

## Related

[ADR 0054](0054-authorization-domain-model.md), [ADR 0065](0065-milestone-8-implementation-decisions.md), [authorization](../architecture/identity/authorization.md), [audits](../audits/README.md).
