# 0073 Scope nodes and scoped assignments

- **Type:** adr
- **Module:** platform
- **Status:** accepted
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** built; `ScopesIT`, `ScopedDecisionTest`. The CI run is in [implementation status](../product/roadmap/implementation-status.md).

## Context

[Milestone 9](../product/roadmap/milestone-9-scoped-assignments.md) lets a role apply at one part of the organization and for a period. [ADR 0054](0054-authorization-domain-model.md) names the concepts; it does not say how a hierarchy is stored or queried, or what the rules are where hierarchy meets deny, administrators and the "only what you hold" rule.

On 2026-12-02 the owner decided: departments nest to any depth; a place can stop inheriting from above; a deny can apply to one place and what lies below it; and nothing may assume that a person belongs to one organization only.

## Decision

### Storage

1. **Places are rows with a parent** (`scope_node`), and **every ancestor pair is stored** (`scope_node_ancestor`: ancestor, descendant, depth, sealed). A change to the tree rewrites the pairs of the moved subtree in the same transaction, with the tenant's root locked so that two changes take turns.
2. **Each tenant has a root node whose ID is the tenant's ID.** It means the whole organization. Every assignment that existed before is at the root.
3. **Depth is at most 32** and a loop is refused.
4. **An assignment** names a user, a role and a node, and may have a start, an end and a suspension. Whether it counts is decided when a decision is made, by the application's clock in UTC. Nothing has to run for it to end.
5. **A module keeps which places each of its records lies in**, in its own table, and asks `ScopeConditions` for the list condition. A record may lie in several.
6. **Every new table is keyed by tenant.** A person's roles are looked up by tenant and person, so one person in several organizations needs no change here (the profile split is [milestone 16](../product/roadmap/milestone-16-multi-tenancy.md)).

### What a role reaches

7. Modules declare **kinds of place** in code, with the kinds each may lie in. Whether a role given at a place passes down is declared per kind and is **off** unless declared; an action can opt out.
8. A question that names no record, and a record of a kind that lies in no place, count **only roles for the whole organization**.
9. **"Does not inherit from above"** stops roles for every record given higher up, those for the whole organization included. It does not stop roles given by relation (they are about the person and the record), nor roles given at the place itself.
10. **A deny at a place** applies to it and everything below, whatever inherits and whatever is cut off. A record lying in two places is refused when either is denied.
11. **Actions administrators keep** (those needed to repair who may do what, ADR 0071) always pass down and through a cut-off, so that no place can be left that nobody above can administer.

### Who may change what

12. Whoever holds role assignment **at a place or above it** works with the assignments there.
13. **Only what you hold:** a role is given at a place only by someone who holds each of its grants there, either at the place or from above where the role held above actually reaches it. A role that stops short (the place is cut off, or the kind does not pass roles down) is not enough, except for an administrator of the place, who could give themselves anything there. A deny of the action anywhere above or below means they do not hold it there.
14. **Administrators:** giving or taking the administrator role, or changing the roles of someone who is an administrator, needs the caller to be an administrator of the place concerned and of every place where that person is one. Actions on an administrator's account need an administrator of the organization.
15. Someone who may assign roles may always **narrow** if they administer the place: suspend, shorten or remove.
16. **The organization keeps one administrator** who counts now and has no end date. Administrators of a part do not count for this.
17. A place with places or roles below it is not deleted. Deleted places accept nothing new.

### The switch

18. `kibootia.access.scopes-enabled` is **off** by default. Off, allows given at a place are ignored; denies and cut-offs stay in force. So switching off can only narrow.

### Explanation

19. `GET /api/v1/users/{userId}/access` names every grant of the user's roles for one action and says whether it counts at a place, using the same rules as decisions. Someone who may view roles only at part of the organization is told about what is held at the place asked about or above it.

## Alternatives considered

| Alternative | Why not chosen |
|---|---|
| Recursive queries over parent links | Every decision would walk the tree; the ancestor rows make it one indexed lookup |
| A path string per node | Moving a subtree rewrites strings, and a record in several places needs string matching |
| Nested sets (left and right numbers) | Every insert renumbers much of the tree |
| The tenant itself as an implicit root, with a null node | Two forms of the same thing in every query and uniqueness rule |
| Denies stop at a cut-off, like allows | Cutting a place off would then remove a restriction, which widens access |
| Switching off also drops denies | The same: switching off would widen access |

## Consequences

- A decision reads the user's assignments, then the ancestors of the places involved. A list for a user with a role below the root adds one condition over the module's link table and the ancestor rows.
- The ancestor rows are derived data. A test rebuilds them from the parent links and compares.
- **Going back to the application of milestone 8 widens access**, because it would read a role given at a department as one for the organization. Remove such assignments before any downgrade ([recipe](../recipes/enable-scoped-assignments.md)).
- Not covered, and left to later milestones:
  - Whoever may manage places changes who reaches which records: by moving them (also out from under a deny) and by cutting them off or reconnecting them, within the places they manage. `access.scopes.manage` is for people trusted with that.
  - Editing a role changes what it gives wherever it is held, a cut-off place included, and a role editor needs to hold a grant only for the organization to add it. `access.roles.manage` is for people trusted with that.
  - Someone who holds assignment for a period can give a role with no end. Bounding what is passed on is delegation ([milestone 14](../product/roadmap/milestone-14-delegation-and-duties.md)).
  - An administrator of a part cannot list users, because user administration is for the organization. They work from a user's ID.
  - `/api/v1/me` and the screens' show-and-hide reflect roles for the whole organization only. The API decides.
  - Lists for a person who sees a large part of a very large collection through places can exceed 150 ms; the [engine measurement](../architecture/identity/engine-measurement.md) shows the shape that avoids it.

## Status

accepted on the owner's delegation of 2026-12-02. Rules 1 to 3, 6, 9 and 10 follow the owner's decisions of that day.

## Related

[ADR 0054](0054-authorization-domain-model.md), [ADR 0055](0055-authorization-decision-contract.md), [ADR 0056](0056-authorization-evaluation-engine.md), [ADR 0071](0071-protecting-administrators.md).
