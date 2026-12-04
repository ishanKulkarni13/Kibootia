# Scope node (place)

- **Type:** reference
- **Module:** shared
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** not applicable (definition).

One part of an organization, such as a faculty, a department or a project; the screens call it a **place**. Places form a tree inside one [tenant](tenant.md), whose root means the whole organization. Applications declare which kinds of place exist; Kibootia ships none. A [role assignment](assignment.md) names a place, and a record may lie in several. A tenant isolates data; a place does not. Decision: [ADR 0073](../../decisions/0073-scope-nodes-and-scoped-assignments.md). Not the same as an [authorization scope](authorization-scope.md).
