# Send identity mail through a mail provider

- **Type:** recipe
- **Module:** identity
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** observed for the mechanism: the deployment rehearsal sends an invitation through the production realm configuration to a mail catcher. Sign-in to a mail server, STARTTLS and TLS are documented, not verified.

## Problem

Invitations, address verification and password reset are mails that Keycloak sends. The Kibootia backend sends none ([ADR 0041](../decisions/0041-user-lifecycle-and-account-model.md)). Without a working mail server nobody can be invited and nobody who registers can verify their address.

## When to use it, and when not to

Every production installation needs it. Locally the mail catcher does the job.

## Prerequisites and compatibility

An SMTP account at any mail provider, and a sender address the provider lets you use. For delivery, set up SPF, DKIM and DMARC for the sender's domain with the provider. Written for Keycloak 26.8.

## Steps

1. In `deploy/.env`:

   ```sh
   SMTP_HOST=smtp.your-provider.example
   SMTP_PORT=587
   SMTP_FROM=no-reply@your-domain.example
   SMTP_USERNAME=your-account
   SMTP_STARTTLS=true
   SMTP_SSL=false
   ```

   For a provider that expects TLS from the first byte, use port 465 with `SMTP_SSL=true` and `SMTP_STARTTLS=false`.
2. Put the password in `deploy/secrets/SMTP_PASSWORD`.
3. Apply: `docker compose -f compose.production.yaml up -d --wait` (the `keycloak-config` step writes it into the realm).

## Configuration and secrets

The names above and the secret file `SMTP_PASSWORD`. The password also ends up in OpenTofu's state.

## Security

Never turn both `SMTP_STARTTLS` and `SMTP_SSL` off towards a server outside your own network: the password and the mails, which hold sign-in links, would cross it in clear text.

## Testing and verification

Invite a test address from the administration area and check that the mail arrives and that its link opens on `https://AUTH_DOMAIN`. Keycloak's admin console has a "Test connection" button under the realm's email settings.

## Observability

Keycloak logs a failed send; the invitation reports an error in the application.

## Removing or replacing it

Change the settings and apply again.

## Related documents

[Container deployment](../operations/deployment/container-deployment.md), [ADR 0045](../decisions/0045-keycloak-operations.md).
