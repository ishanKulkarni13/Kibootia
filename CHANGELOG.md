# Changelog

All notable changes to Kibootia. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the
versions follow [Semantic Versioning](https://semver.org/). Each version has three kinds of note that a fork needs:
**Changed** (what the application does differently), **Upgrade** (what a fork that has copied the repository must do to take
the version) and **Security** (what was found or fixed). Commits follow Conventional Commits, so the history has the detail.

## [Unreleased]

### Added

- Roles at parts of the organization (milestone 9, [ADR 0073](kibootia-docs/decisions/0073-scope-nodes-and-scoped-assignments.md)):
  applications declare kinds of place, places form a tree per organization, and an assignment names a user, a role and a
  place, with an optional start, end and suspension. Lists are filtered by place inside the database. Switched off by
  default (`kibootia.access.scopes-enabled`, [recipe](kibootia-docs/recipes/enable-scoped-assignments.md)).
- Screens for places and assignments, and an explanation of why a user may or may not do something at a place.

### Upgrade

- New migration in `access`: existing role assignments become assignments for the whole organization, with no end. What
  anyone may do does not change.
- A module's `PermissionProvider` may now declare `scopeTypes()`; `ResourceRef` carries the places of a record, and a
  list condition can be built with `ScopeConditions`. `AccessFilter` has new alternatives: code that turns a filter into
  a query must handle them, and `ownerOnly()` refuses the ones it does not know.
- **Before going back to 0.1.0, remove every role given at a place.** The older version would read it as a role for the
  whole organization.

## [0.1.0] - 2026-12-04

The first release.

### Added

- A decision contract with reasons for every decision, grants with a reach, deny grants behind a switch, and an optional Open
  Policy Agent guardrail that can only narrow what roles allow (milestones 7 and 8, ADRs 0053 to 0055, 0064 to 0066).
- Architecture hardening (milestone 5.1): module dependencies declared and checked, foreign keys inside a module, versioned
  events with golden files, failed-event retention and a gauge, no database transaction across a call to Keycloak or object
  storage (rule 13), a bounded retry for the Keycloak calls that are safe to repeat, and a durable cleanup of a failed
  invitation (ADRs 0057 to 0059).
- Edge hardening of the Next.js server: a Content-Security-Policy with a nonce (report-only by default), HSTS, `__Host-`
  cookies over https, a key ring for the session secret, a timeout and a size limit on the `/api` proxy, and a production
  start that refuses to fall back to localhost (ADR 0063).
- CI: coverage reports, CodeQL, dependency review, a software bill of materials per image, infrastructure and documentation
  checks, every action pinned to an upstream commit (ADR 0061).
- A dashboard in the local Grafana for the metrics the application defines.
- Administration: a screen for failed events, deny grants in the role editor, and actions only the system performs
  (ADR 0067).
- The Apache License, Version 2.0 ([ADR 0068](kibootia-docs/decisions/0068-apache-2-0-licence.md)).
- A reference production deployment in `deploy/`: Docker Compose with a TLS proxy, secrets as files, a one-shot
  migration and realm step, backup and restore, rehearsed in CI
  ([container deployment](kibootia-docs/operations/deployment/container-deployment.md)).
- Production mode (`KIBOOTIA_ENVIRONMENT=production`): both applications refuse to start on development defaults.
- Secrets can be read from mounted files, and a `migrate` command applies database migrations and exits.
- Recipes for mail, Vault Agent, SeaweedFS, malware scanning, telemetry, server-side sessions and RabbitMQ; all but
  mail are documented and not verified.

### Upgrade

- `IdentityProviderAdmin` has a new method, `hasAccount(email)`; an own implementation must add it.
- The shared realm's `smtp` variable takes optional `username`, `password`, `starttls` and `ssl`.
- `platform.directory.UserDirectory` is gone: `access` and `audit` each declare what they need to know about users
  (`UserAccounts`, `ActorNames`), and `identity` implements both.
- A module declares its own rate limits (`RateLimitProvider`) in place of the `RateLimitCategory` enum, and a limit
  that names none stops the application. The settings and metric tags are unchanged.
- A module that needs a setting at startup says so with a `RequiredSettings` bean listed in
  `META-INF/spring.factories`.
- What every feature that keeps a file does the same way is in `platform.files.Attachments` and `FileView`.
- The frontend takes permission names from `src/lib/permissions.gen.ts`, which `pnpm api:generate` writes from
  `backend/permissions.json`. The shared parts of the page shell are in `src/components/shell`.
- The local `lgtm` container mounts `infra/grafana`; recreate it (`pnpm infra:up`) to see the dashboard.
- `Authorization.require`, `can` and `decide` without a record throw for an action on a record. Pass the record, or use
  `requireFilter`, `requireForSomeRecords` or `canForSomeRecords`. A `PolicyDecisionPoint` must implement `isOnRecord`.
- A role that gave user management or role assignment to people who are not administrators no longer lets them act
  on administrators.
- `SESSION_SECRET` may now list several keys separated by commas, newest first. A single key works as before. In production
  `PUBLIC_BASE_URL`, `KEYCLOAK_ISSUER` and `API_BASE_URL` must be set: nothing falls back to localhost.
- Over https the session and login cookies are named `__Host-kibootia_session` and `__Host-kibootia_login`, so everyone signs
  in once more after the upgrade.
- New migrations in `access` (foreign keys; rows of roles that no longer exist are removed first) and `platform`
  (`event_publication.serialized_event` becomes `TEXT`). They run at startup.
- `EventContext` has a `schemaVersion`. Events that were queued before the upgrade are still read (their version is 0).
- A handler that calls another system must declare `@DurableEventListener(transactional = false)`; architecture rule 13 fails
  the build otherwise.
- The purges that jobs run are actions only the system performs: they no longer appear in the role editor, and a grant of one
  is refused. Rows that already exist are ignored.

### Security

- Asking whether someone may do an action on a record, without naming the record, is now a programming error instead of
  a yes for anyone who may do it to some record.
- A role can no longer be deleted while it is being assigned.
- Only an administrator can change an administrator's roles, or disable, enable, delete, restore or erase an
  administrator. Taking a role or a grant away is now checked like giving it, and imposing or lifting a deny needs
  the action for every record. A deny grant can no longer take role and account administration away from an
  administrator ([ADR 0071](kibootia-docs/decisions/0071-protecting-administrators.md)).
- OPA now runs with `--watch`: before, an edit of the policy files did nothing until OPA was restarted. On Docker
  Desktop for Windows or macOS a restart is still needed.
- Role assignment requires holding the permissions of the role given (milestone 5.1, closes finding S1).
- The Trivy action in CI was pinned to a commit that is not part of the upstream repository; it is replaced by the signed
  upstream release (ADR 0061).
