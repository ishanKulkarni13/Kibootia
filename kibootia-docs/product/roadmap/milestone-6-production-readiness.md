# Milestone 6: Production Readiness and First Release

- **Type:** spec
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** built; the deployment rehearsal passed in CI run 47373356105. What is verified and what is only documented is in [implementation status](implementation-status.md). Not done: a trial on a real server, an S3 state backend and signed releases ([ADR 0072](../../decisions/0072-milestone-6-implementation-decisions.md)). Released as [v0.1.0](https://github.com/ishanKulkarni13/Kibootia/releases/tag/v0.1.0) on 2026-12-04, after a full run on `main` with the end-to-end test and the rehearsal (run 47387823206), started by hand; a scheduled nightly run after that day had not happened yet when this was written.

## Scope

The reference production deployment, the production guards, the first recipes and the first release. Decisions: [ADR 0032](../../decisions/0032-secrets-from-environment-and-files.md), [ADR 0037](../../decisions/0037-single-server-compose-reference-deployment.md), [ADR 0045](../../decisions/0045-keycloak-operations.md), [ADR 0047](../../decisions/0047-health-exposure-and-container-images.md).

## Completion criteria (rewritten on 2026-11-08 after the second decision round; approved by the owner the same day, OQ-49)

- Container images build and are scanned for the backend and the Next.js server.
- The single-server reference deployment works: reverse proxy with TLS, Keycloak on `auth.<domain>` with its admin console blocked, a separate migration step, an OpenTofu realm step with the production overlay, secrets from Docker secrets or files, health checks on the management port, backup guidance covering MySQL, PostgreSQL and storage together, and rollback guidance ([container deployment](../../operations/deployment/container-deployment.md)).
- OpenTofu's state backend works on the recommended production S3 service, or the root-only file fallback is documented (check OQ-47).
- Production startup fails when development defaults are detected (demo realm, demo passwords, development client secrets, seed data).
- The threat model is complete for every shipped capability.
- The first recipes exist and are marked documented or verified: policy engine (OPA), Vault Agent, RabbitMQ, self-hosted S3 (SeaweedFS), malware scanning, a production telemetry backend, a server-side session store, and production Keycloak email settings.
- The licence is chosen and recorded (OQ-48: **done**, Apache-2.0, [ADR 0068](../../decisions/0068-apache-2-0-licence.md)), and Keycloak's production SMTP guidance is written (OQ-36).
- Nightly end-to-end tests pass, a release tag exists, and the changelog carries upgrade and security notes ([ADR 0023](../../decisions/0023-template-fork-adoption-model.md)).
- All of the above pass in CI ([verification standard](../../engineering/testing/verification-standard.md)).
