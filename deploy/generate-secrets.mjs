// Makes the secret files of the reference deployment, each with a random value, and never overwrites one.
//
//   node deploy/generate-secrets.mjs [directory]
//
// The directory (deploy/secrets by default) is for its owner only. The files are readable by the container users that
// mount them. SMTP_PASSWORD is created empty: put your mail provider's password in it.
import { randomBytes } from "node:crypto";
import { chmodSync, existsSync, mkdirSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const directory = resolve(process.argv[2] ?? join(dirname(fileURLToPath(import.meta.url)), "secrets"));

const generated = [
  "MYSQL_PASSWORD",
  "MYSQL_ROOT_PASSWORD",
  "KC_DB_PASSWORD",
  "KEYCLOAK_ADMIN_PASSWORD",
  "KEYCLOAK_WEB_CLIENT_SECRET",
  "KEYCLOAK_ADMIN_CLIENT_SECRET",
  "SESSION_SECRET",
  "KIBOOTIA_FILES_ACCESS_KEY",
  "KIBOOTIA_FILES_SECRET_KEY",
];

mkdirSync(directory, { recursive: true, mode: 0o700 });
chmodSync(directory, 0o700);

for (const name of [...generated, "SMTP_PASSWORD"]) {
  const path = join(directory, name);
  if (existsSync(path)) {
    console.log(`kept     ${name}`);
    continue;
  }
  writeFileSync(path, name === "SMTP_PASSWORD" ? "" : randomBytes(32).toString("base64url"), { mode: 0o444 });
  console.log(`created  ${name}`);
}
console.log(`Secrets are in ${directory}. Back them up somewhere safe and separate from the data.`);
