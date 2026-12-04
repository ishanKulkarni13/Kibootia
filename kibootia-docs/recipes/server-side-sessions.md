# Keep sessions on the server

- **Type:** recipe
- **Module:** identity
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** planned. Documented, not built: there is no session store and no back-channel logout endpoint.

## Problem

A session lives in an encrypted cookie. The server cannot end one: when a user is disabled, the backend refuses their requests at once and Keycloak refuses to refresh their tokens, but the cookie itself stays until it expires, and a stolen copy keeps working until then.

## When to use it, and when not to

Use it when you must be able to end a particular session at once, or sign a user out of Kibootia when they sign out elsewhere in the same organization. It adds a store to operate and to keep available.

## Prerequisites and compatibility

A Redis-compatible store on the internal network. The cookie handling is in `frontend/src/lib/session.ts` ([ADR 0026](../decisions/0026-nextjs-bff-session.md)).

## Steps

1. Replace what `writeSession`, `readSession` and `clearSessionCookies` keep: store the sealed session in the store under a random identifier of at least 128 bits, and put only that identifier in the cookie, with the same cookie attributes and the `__Host-` prefix.
2. Give each entry the session's lifetime as its expiry, and delete it at sign-out.
3. Index entries by Keycloak's session ID (`sid`), and add a back-channel logout route that verifies Keycloak's logout token (signature, issuer, audience, event claim) and deletes them ([ADR 0063](../decisions/0063-bff-and-edge-hardening.md), item 7). Set the client's back-channel logout URL in `infra/keycloak/base`.
4. Keep the refresh single-flight across instances: take a short lock in the store around a refresh, because Keycloak rotates refresh tokens.

## Configuration and secrets

The store's address and password, read like other secrets, and listed as required settings while it is on.

## Security

The store then holds tokens: require a password and TLS, publish no port, and keep the values sealed. If the store is unreachable, treat every request as signed out.

## Testing and verification

Sign out and check that a copied cookie no longer works; end the session in Keycloak and check the same; stop the store and check that nothing is served as signed in.

## Observability

Count store errors and logouts received.

## Removing or replacing it

Go back to the cookie session; everyone signs in once more.

## Related documents

[ADR 0026](../decisions/0026-nextjs-bff-session.md), [ADR 0063](../decisions/0063-bff-and-edge-hardening.md), [threat model](../operations/security/threat-model.md).
