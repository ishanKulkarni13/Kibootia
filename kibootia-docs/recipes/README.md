# Recipes

- **Type:** reference
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** not applicable (index).

Task-oriented guides for things a fork does on purpose: remove or switch off what ships by default, and add optional integrations ([ADR 0036](../decisions/0036-technology-catalogue-and-recipes-areas.md)). A recipe is "documented, not verified" unless CI covers it, and each says which. The first recipes are the removal recipes of [milestone 5](../product/roadmap/milestone-5-example-feature.md), which CI runs; the integration recipes named in the [technology catalogue](../technology/README.md#recipes) arrive with [milestone 6](../product/roadmap/milestone-6-production-readiness.md).

| Recipe | What it does | CI |
|---|---|---|
| [remove-notes.md](remove-notes.md) | Deletes the example feature, its table, screens and permissions with one script | `module-removal`, row "notes (removed)" |
| [disable-files.md](disable-files.md) | Starts the application with the object storage module off | `module-removal`, row "files (switched off)" |
| [disable-observability.md](disable-observability.md) | Starts the application with telemetry export off | `module-removal`, row "observability (switched off)" |
| [enable-deny-grants.md](enable-deny-grants.md) | Lets roles take an action away whatever other roles give | `DenyGrantsIT` in the backend job |
| [enable-opa-guardrails.md](enable-opa-guardrails.md) | Adds an Open Policy Agent policy that can refuse chosen actions above roles | `OpaGuardrailIT` in the backend job; the policy in the `policy` job |
| [enable-scoped-assignments.md](enable-scoped-assignments.md) | Gives roles at parts of the organization, for a period | `ScopesIT` and `ScopesSwitchedOffIT` in the backend job |
| [keycloak-smtp.md](keycloak-smtp.md) | Sends invitations and verification mail through a mail provider | `deploy-smoke`, with a mail catcher; provider sign-in not verified |
| [vault-agent.md](vault-agent.md) | Renders the secret files from Vault | none: documented, not verified |
| [seaweedfs.md](seaweedfs.md) | Replaces the object store with SeaweedFS | none: documented, not verified |
| [malware-scanning.md](malware-scanning.md) | Scans uploads with ClamAV through the inspection hook | none: documented, not verified |
| [telemetry-backend.md](telemetry-backend.md) | Sends traces, metrics and logs to a production backend | none: documented, not verified |
| [server-side-sessions.md](server-side-sessions.md) | Keeps sessions in a store, so that one can be ended at once | none: documented, not built |
| [rabbitmq.md](rabbitmq.md) | Publishes domain events to a broker | none: documented, not verified |

The row "notes, files and observability (all)" runs the three removal switches together. The policy-engine recipe of milestone 6 is [enable-opa-guardrails.md](enable-opa-guardrails.md).
