# 0072 Milestone 6 implementation decisions

- **Type:** adr
- **Module:** platform
- **Status:** accepted
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** observed (local targeted tests); the deployment rehearsal runs in CI, see [implementation status](../product/roadmap/implementation-status.md).

Accepted on the owner's delegation of 2026-12-02.

## Context

[Milestone 6](../product/roadmap/milestone-6-production-readiness.md) left details open that its ADRs ([0032](0032-secrets-from-environment-and-files.md), [0037](0037-single-server-compose-reference-deployment.md), [0045](0045-keycloak-operations.md)) did not settle.

## Decision

1. **The proxy is Traefik**, not Caddy, which ADR 0037 named as an example. Request-rate limits at the proxy are required, and Traefik has them built in, while Caddy needs a plugin built into a custom image. It gets its routes from a file and has no access to the Docker socket.
2. **The proxy lists what it passes on.** Of Keycloak only the Kibootia realm's pages and their static files; everything else, the admin console and the master realm included, is not routed.
3. **Production is declared, not guessed**: `KIBOOTIA_ENVIRONMENT=production`. Each module states what is unfit for production through its required settings, and the Next.js server does the same. A value other than `development` or `production` is refused. The default is `development`, so an installation that does not set it is not protected; the reference deployment sets it.
4. **Demo accounts are checked at start** against Keycloak. If Keycloak cannot be reached, the application starts and logs an error, because refusing would turn a Keycloak restart into an outage of Kibootia.
5. **Secrets as files**: the backend reads every file in `/run/secrets` as a setting of that name; the Next.js server reads `NAME_FILE`.
6. **Migrations are the application's own image run with `migrate`**, which needs only the database settings.
7. **OpenTofu's state is a file in a volume only root can read** (the fallback ADR 0045 names). An S3 backend with locking was not set up, because there is no real S3 service to check it against (OQ-47).
8. **Mail (OQ-36)**: any provider's SMTP, with STARTTLS (port 587, the default) or TLS (465), and a user name and password where asked.
9. **Backups stop the writers** while they run, so that accounts, profiles and files agree.
10. **The integration recipes are documented, not verified**, except where a row of CI says otherwise. No server-side session store, malware scanner or message broker is built.

## Alternatives considered

| Alternative | Why not chosen |
|---|---|
| Caddy with a rate-limit plugin | A custom proxy build to maintain and scan |
| Infer production from `NODE_ENV` or the addresses | The local containers run production builds |
| Hot backups | Keycloak and MySQL dumped at different moments can disagree about which accounts exist |

## Consequences

- A fork gets a deployment that CI rebuilds from nothing, but nobody has run on a real server.
- Backups cost downtime of a few minutes.

## Status

accepted.

## Related

[Container deployment](../operations/deployment/container-deployment.md), [application configuration](../operations/configuration/application-configuration.md), [recipes](../recipes/README.md).
