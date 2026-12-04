# Give roles at parts of the organization

- **Type:** recipe
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** built (`ScopesIT` and `ScopesSwitchedOffIT` start the application with the switch on and off, against test kinds of place). The CI runs are in [implementation status](../product/roadmap/implementation-status.md).

## Problem

A role holds for the whole organization. "Editor in the Physics department, until June" cannot be said. With places, an assignment names a part of the organization and, if wanted, a period ([ADR 0073](../decisions/0073-scope-nodes-and-scoped-assignments.md)).

## When to use it, and when not to

Use it when the same action must be allowed for some records and not others because of where they belong. Do not use it for "only my own records": the reach `relation:owner` does that without any place.

## Prerequisites and compatibility

Milestone 9 or later. **The application as shipped declares no kind of place**, so switching this on alone shows an empty list of places: a developer first has to declare kinds and say where records lie (steps 1 and 2).

## Steps

1. **Declare the kinds of place** in your module's `PermissionProvider`:

    ```java
    @Override
    public List<ScopeType> scopeTypes() {
        return List.of(ScopeType.of("university.faculty", "A faculty").inheriting(),
                ScopeType.of("university.department", "A department")
                    .under("university.faculty", "university.department")
                    .inheriting());
    }
    ```

    `under` names the kinds a place may lie in (by default only the organization). `inheriting` lets a role given there pass down to the places below; without it a role counts only at the place itself.

2. **Say where your records lie.** Declare the resource type with `.inScopes()`, keep the places of each record in a table of your module (`tenant_id`, `record_id`, `scope_node_id`), pass them to `ResourceRef.inScopes(...)`, and turn the list filter into SQL with `ScopeConditions`. To create a record in a place, require the action there: `authorization.requireIn(action, place)`. `ScopeFixtures` in the backend tests is a complete small example.

3. **Switch it on:** `kibootia.access.scopes-enabled=true` (environment `KIBOOTIA_ACCESS_SCOPES_ENABLED=true`) and restart the backend.

4. **Create the places** on the screen Places under administration, or with `POST /api/v1/scopes`. This needs `access.scopes.manage` at the place above.

5. **Give a role at a place** on a user's page under "Where and until when", or with `POST /api/v1/users/{userId}/assignments`. The same card explains why someone may or may not do something at a place.

## Configuration and secrets

`kibootia.access.scopes-enabled` (no secret).

## Security

- Roles given before are for the whole organization and stay as they were.
- A role can be given at a place only by someone who holds all it grants there. A role from higher up counts only where it reaches, so not at a cut-off place, unless they administer the place.
- A role at a place does not count for questions that name no record, or for records that lie in no place.
- "Does not inherit from above" and deny grants only narrow. Both stay in force when the switch is off.
- Switching the setting off ignores the roles given at places, so access can only get narrower.
- **Before going back to an older version of the application, remove every role given at a place.** An older version does not know about places and would read such a role as one for the whole organization.

## Removal

Remove the assignments at places and the places themselves, then set the switch back to `false`.
