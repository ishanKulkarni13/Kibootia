# Deliver secrets with Vault Agent

- **Type:** recipe
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** planned. Documented, not verified: nothing in CI runs Vault. What it relies on, reading secrets from files, is built and tested.

## Problem

Secret files made by hand on a server are not rotated, not audited and easy to copy.

## When to use it, and when not to

Use it when your organization already runs Vault, or needs rotation and an audit trail of who read what. A small single-server installation is usually fine with the generated files.

## Prerequisites and compatibility

A Vault server you operate, a KV version 2 secrets engine and an AppRole for this installation. The reference [deployment](../operations/deployment/container-deployment.md) reads secrets from `SECRETS_DIR` ([ADR 0032](../decisions/0032-secrets-from-environment-and-files.md)); Kibootia has no Vault client and needs none.

## Steps

1. Store one value per secret under, for example, `kv/kibootia/production`, with the file names of `deploy/generate-secrets.mjs` as keys.
2. Run Vault Agent on the server with one template per secret that renders into a directory readable by its owner only:

   ```hcl
   template {
     destination = "/run/kibootia-secrets/SESSION_SECRET"
     perms       = "0444"
     contents    = "{{ with secret \"kv/data/kibootia/production\" }}{{ .Data.data.SESSION_SECRET }}{{ end }}"
   }
   ```

3. Make `/run/kibootia-secrets` `0700`, set `SECRETS_DIR=/run/kibootia-secrets` in `deploy/.env`, and start the deployment after the agent has rendered every file.

## Configuration and secrets

The agent's AppRole credentials are the one secret left on the server.

## Security

Give the AppRole read access to this installation's path only. A rendered file is as exposed as a hand-made one; the gain is rotation, revocation and audit.

## Testing and verification

`docker compose -f compose.production.yaml config` resolves the files; the applications refuse to start if a required one is empty.

## Observability

Vault's audit device records each read.

## Removing or replacing it

Point `SECRETS_DIR` back at a directory of files. The applications read a secret at start, so after any rotation recreate the containers. Rotating a database or Keycloak password also means changing it in that server first.

## Related documents

[Secrets management](../operations/security/secrets-management.md), [ADR 0015](../decisions/0015-vault-for-production-secrets.md).
