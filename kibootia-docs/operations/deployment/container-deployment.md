# Container Deployment

- **Type:** spec
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** verified on the CI runner. The reference deployment is in `deploy/`; the CI job "Deployment rehearsal" starts it from nothing, uses it, backs it up and restores it. No installation on a real server, with a public domain, a public certificate authority or a real mail provider, has been tried. The CI runs are in [implementation status](../../product/roadmap/implementation-status.md).

Decisions: [ADR 0037](../../decisions/0037-single-server-compose-reference-deployment.md), [ADR 0045](../../decisions/0045-keycloak-operations.md), [ADR 0072](../../decisions/0072-milestone-6-implementation-decisions.md).

## Scope (owner decision of 2026-10-28)

Local development and one **reference production deployment**: a single virtual machine running Docker Compose behind a reverse proxy that obtains TLS certificates automatically. Kubernetes is not an initial requirement. Staging and other environments, and the choice of hosting, are left to each application.

A successful local Compose start is not evidence of production readiness. Local conveniences (demo accounts, development secrets, exposed ports, the all-in-one telemetry container, the mail catcher) must not carry into production.

## What runs

| Service | What it is | Reachable from outside |
|---|---|---|
| `proxy` | Traefik: TLS, certificates, routing, request-rate limits | Ports 80 and 443 |
| `frontend` | The Next.js server | Through the proxy, at `https://APP_DOMAIN` |
| `backend` | The Spring application | No |
| `keycloak` | Production mode | Only the Kibootia realm's pages, at `https://AUTH_DOMAIN`. The admin console listens on the server's loopback address, port 8180 |
| `keycloak-db`, `mysql`, `rustfs` | PostgreSQL for Keycloak, MySQL, object storage | No |
| `migrate` | One-shot: database migrations | No |
| `keycloak-config` | One-shot: the realm, with OpenTofu and `infra/keycloak/overlays/production` | No |

The order of a start is: databases, then `migrate` and `keycloak-config`, each of which must succeed, then the applications. The backend runs with migrations off.

## Before the first start

1. A server with Docker Engine and the Compose plugin, 4 GB of memory or more (a starting point, not a measured sizing), and ports 80 and 443 open.
2. Two DNS names pointing at it, for example `app.example.org` and `auth.example.org`.
3. An account with a mail provider that offers SMTP. Invitations, address verification and password reset go by mail.
4. A copy of the repository on the server.

## First start

```sh
cd deploy
cp .env.example .env          # fill in the names, the mail server and the first administrator's address
node generate-secrets.mjs     # writes deploy/secrets/, never overwrites
printf '%s' 'the-mail-password' > secrets/SMTP_PASSWORD
docker compose -f compose.production.yaml up -d --build --wait
```

`generate-secrets.mjs` needs Node.js; without it, write each file by hand with a long random value. `SMTP_PASSWORD` is created empty and read-only: replace the file (`chmod u+w` first).

Then open `https://APP_DOMAIN`, register with the address given as `KIBOOTIA_BOOTSTRAP_ADMIN_EMAIL`, verify it with the mail that arrives, and sign in again: that account is the first administrator ([user lifecycle](../../decisions/0041-user-lifecycle-and-account-model.md)). Empty the setting afterwards and run the `up` command again.

**Registration is open**: anyone who can reach the site can create an account, which holds only the default role. For an invite-only application, set `registration_allowed = false` in `infra/keycloak/base/main.tf`.

## Configuration and secrets

Settings are in `deploy/.env`; every name is in `deploy/.env.example`. Secrets are files in `deploy/secrets/`, mounted into the containers that need them and no others ([secrets management](../security/secrets-management.md), [application configuration](../configuration/application-configuration.md#secrets-as-files)). The directory and the `tofu_state` volume (which holds secrets in plain text, readable by root only) are as sensitive as the database.

With `KIBOOTIA_ENVIRONMENT=production`, which the Compose file sets, both applications refuse to start on development defaults and name the setting ([application configuration](../configuration/application-configuration.md#production)). Kibootia loads no seed data; the demo accounts exist only in the local realm overlay, and the backend also refuses to start while they exist in Keycloak.

## The admin console

It is never reachable from the internet. From your own computer:

```sh
ssh -L 8180:127.0.0.1:8180 you@server
```

Then open `http://localhost:8180/admin` and sign in as `admin` with the password in `secrets/KEYCLOAK_ADMIN_PASSWORD`. Create a named administrator account with a second factor there and delete the `admin` account's use from daily work. Changes to the Kibootia realm made in the console are overwritten by the next start: change `infra/keycloak/` instead.

## Request limits

The proxy limits requests per client address (`deploy/traefik/dynamic.yaml`): 50 a second with bursts of 100 for the application, 20 a second with bursts of 60 for the sign-in pages. Many people behind one address (an office network) share these; raise them if real users are refused. The application separately limits sensitive actions per user.

If you put another proxy or a load balancer in front of Traefik, configure Traefik to trust its forwarded headers and raise `TRUSTED_PROXY_HOPS`, or every client appears to have the same address.

## Backup and restore

```sh
deploy/backup.sh /somewhere/backup-2026-01-31
```

It stops the proxy, the applications, Keycloak and the file store, dumps MySQL and Keycloak's PostgreSQL, copies the file store and the realm state, and starts them again. **There is downtime while it runs.** It is stopped on purpose: accounts in Keycloak, profiles in MySQL and files in storage then agree with each other after a restore. The output is readable only by whoever ran it, and is not encrypted: encrypt it before it leaves the server, and keep the secret files separately.

To restore, on a server with empty volumes and the same `.env` and secret files:

```sh
deploy/restore.sh /somewhere/backup-2026-01-31
```

It refuses to write into a database that already has tables. Try a restore before you need one. The rehearsal in CI does one on every run.

With a managed MySQL or object store, use the provider's backups instead and take them at the same moment as Keycloak's.

## Upgrading

1. Read the release's "Upgrade" and "Security" notes in `CHANGELOG.md`.
2. Take a backup.
3. Update the repository, then `docker compose -f compose.production.yaml up -d --build --wait`. Migrations run first; if they fail, the applications are not replaced.

## Rolling back

Start the previous version of the repository with the same command. Migrations are forward only; a release keeps the previous version working on the new schema where it can (expand, then contract, [schema migrations](../../architecture/data/schema-migrations.md)), and its upgrade notes say when it cannot. In that case, roll back by restoring the backup taken before the upgrade, which loses what happened since.

## Using managed services

Recommended over containers where available. Point `SPRING_DATASOURCE_URL` (both `migrate` and `backend`) at a managed MySQL 8.4 and remove the `mysql` service; set `KIBOOTIA_FILES_ENDPOINT`, and the two key files, to a managed S3-compatible store and remove `rustfs`. `backup.sh` covers only what runs here: adjust it. None of these has been tried.

## What this deployment does not do

- **One server.** Its failure stops everything. More than one instance of the applications needs a shared session secret (already the case), a load balancer, and the databases and storage off this server. The jobs and events are safe with several instances (`TwoInstancesIT`); the deployment for it is not written.
- **No telemetry backend.** Logs are in Docker's log files, rotated at 100 MB per service. See the [telemetry recipe](../../recipes/telemetry-backend.md).
- **No alerting, no log shipping, no host hardening.** The server's updates, SSH access and firewall are yours.
- **No published or signed images.** Images are built on the server from the repository.

## Rehearsal

`deploy/rehearsal/run.sh --throwaway-machine` is what CI runs: the Compose file with a mail catcher added and the proxy's self-signed certificate, under `kibootia.test`. It checks that only 80 and 443 are open, that the admin console and the master realm cannot be reached (including with encoded and dotted paths), the rate limit, refusal of development settings, a browser journey with an invitation by mail, that no secret value is in the logs, and backup, removal of the volumes and restore. It removes the volumes of the project `kibootia-prod` and refuses to start if any exist.
