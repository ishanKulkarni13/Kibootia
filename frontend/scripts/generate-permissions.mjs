// Writes src/lib/permissions.gen.ts from the permission names the backend declares (backend/permissions.json, written by
// PermissionCatalogueContractIT). Part of `pnpm --filter kibootia-frontend api:generate`; CI fails when it is stale.
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const names = JSON.parse(readFileSync(join(root, "..", "backend", "permissions.json"), "utf8"));
const key = (name) => name.toUpperCase().replace(/[.-]/g, "_");

const lines = [
  "// Generated from backend/permissions.json by `pnpm --filter kibootia-frontend api:generate`. Do not edit.",
  "",
  "/** Every permission a role can be given, by the names the backend declares. */",
  "export const PERMISSION = {",
  ...names.map((name) => `  ${key(name)}: "${name}",`),
  "} as const;",
  "",
];
writeFileSync(join(root, "src", "lib", "permissions.gen.ts"), lines.join("\n"));
console.log(`Wrote ${names.length} permissions to src/lib/permissions.gen.ts`);
