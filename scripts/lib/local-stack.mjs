// What the scripts that measure or check a running local stack share. Never point it at anything but a local or a
// throwaway stack: it signs in with the demo passwords and creates a Keycloak client that accepts them.
import { randomUUID } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

export const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
export const api = process.env.API_URL ?? "http://localhost:8080";
const keycloak = process.env.KEYCLOAK_URL ?? "http://localhost:8180";

const envFile = process.env.ENV_FILE ?? join(root, ".env");
const fromFile = Object.fromEntries(
  (existsSync(envFile) ? readFileSync(envFile, "utf8") : "")
    .split(/\r?\n/)
    .filter((line) => line.includes("=") && !line.startsWith("#"))
    .map((line) => [line.slice(0, line.indexOf("=")), line.slice(line.indexOf("=") + 1)]),
);

/** A setting from the environment, or from the stack's .env file. */
export function setting(name) {
  const value = process.env[name] ?? fromFile[name];
  if (!value) {
    console.error(`Set ${name} (see the .env of the stack).`);
    process.exit(2);
  }
  return value;
}

async function token(realm, form) {
  const response = await fetch(`${keycloak}/realms/${realm}/protocol/openid-connect/token`, {
    method: "POST",
    body: new URLSearchParams(form),
  });
  if (!response.ok) throw new Error(`Token request to ${realm} failed: ${response.status} ${await response.text()}`);
  return (await response.json()).access_token;
}

async function keycloakAdmin(method, path, body) {
  const bearer = await token("master", {
    grant_type: "password",
    client_id: "admin-cli",
    username: "admin",
    password: setting("KEYCLOAK_ADMIN_PASSWORD"),
  });
  const response = await fetch(`${keycloak}/admin/realms/kibootia${path}`, {
    method,
    headers: { authorization: `Bearer ${bearer}`, "content-type": "application/json" },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${await response.text()}`);
  return response;
}

/**
 * Runs {@code work} with a function that signs a user in, using a Keycloak client that exists only meanwhile.
 *
 * @param work receives {@code login(username, password)}, which answers an access token for the API
 */
export async function withSignIn(work) {
  const clientId = `local-script-${randomUUID()}`;
  const created = await keycloakAdmin("POST", "/clients", {
    clientId,
    publicClient: true,
    directAccessGrantsEnabled: true,
    standardFlowEnabled: false,
    protocolMappers: [
      {
        name: "api-audience",
        protocol: "openid-connect",
        protocolMapper: "oidc-audience-mapper",
        config: { "included.custom.audience": "kibootia-api", "access.token.claim": "true" },
      },
    ],
  });
  const clientPath = new URL(created.headers.get("location")).pathname.replace(/^.*\/admin\/realms\/kibootia/, "");
  try {
    return await work((username, password) =>
      token("kibootia", { grant_type: "password", client_id: clientId, username, password, scope: "openid email profile" }),
    );
  } finally {
    await keycloakAdmin("DELETE", clientPath);
  }
}
