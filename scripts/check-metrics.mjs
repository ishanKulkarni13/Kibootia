// Shows that every metric the application defines reaches the local Grafana stack, and that the dashboard is loaded
// (milestone 5.1, acceptance criterion 5). It causes what an ordinary run does not: refused requests past a rate limit,
// a failing storage call, purge runs and one failing purge. It restarts the backend with a short purge schedule,
// renames a table for a minute and stops the object store for a moment, so run it ONLY against a throwaway stack
// (CI does, after the end-to-end tests):
//
//   node scripts/check-metrics.mjs --throwaway-stack
import { spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { api, root, setting, withSignIn } from "./lib/local-stack.mjs";

if (!process.argv.includes("--throwaway-stack")) {
  console.error("This changes the stack it runs against. Pass --throwaway-stack if that stack can be thrown away.");
  process.exit(2);
}

const sleep = (seconds) => new Promise((resolve) => setTimeout(resolve, seconds * 1000));

const override = join(mkdtempSync(join(tmpdir(), "kibootia-metrics-")), "override.yaml");
writeFileSync(
  override,
  'services:\n  backend:\n    environment:\n      KIBOOTIA_JOBS_RETENTION_CRON: "*/10 * * * * *"\n',
);

const profiles = new Set([...setting("COMPOSE_PROFILES").split(","), "apps"]);

function compose(args, { withOverride = false, input } = {}) {
  const files = ["-f", join(root, "compose.yaml"), ...(withOverride ? ["-f", override] : [])];
  const result = spawnSync("docker", ["compose", ...files, ...args], {
    cwd: root,
    encoding: "utf8",
    input,
    env: { ...process.env, COMPOSE_PROFILES: [...profiles].join(",") },
  });
  if (result.status !== 0) throw new Error(`docker compose ${args.join(" ")} failed:\n${result.stderr}`);
  return result.stdout;
}

const sql = (statement) =>
  compose(["exec", "-T", "mysql", "sh", "-c", 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'], {
    input: `${statement};\n`,
  });

const inTelemetry = (...args) => compose(["exec", "-T", "lgtm", "curl", "-s", ...args]);

async function refusedByRateLimit(login) {
  const token = await login("demo-admin", setting("DEMO_ADMIN_PASSWORD"));
  // Deleting a role that does not exist changes nothing and still counts against the allowance of 120 a minute.
  for (let i = 0; i < 200; i += 1) {
    const response = await fetch(`${api}/api/v1/roles/${randomUUID()}`, {
      method: "DELETE",
      headers: { authorization: `Bearer ${token}` },
    });
    await response.arrayBuffer();
    if (response.status === 429) return;
  }
  throw new Error("The rate limiter never refused a request.");
}

async function failedByStorage(login) {
  const token = await login("demo", setting("DEMO_USER_PASSWORD"));
  const form = new FormData();
  // The smallest valid PNG: one pixel.
  const png = Buffer.from(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
    "base64",
  );
  form.set("file", new Blob([png], { type: "image/png" }), "pixel.png");
  compose(["stop", "rustfs"]);
  try {
    const response = await fetch(`${api}/api/v1/me/avatar`, {
      method: "PUT",
      headers: { authorization: `Bearer ${token}` },
      body: form,
    });
    console.log(`An upload while the object store is stopped was answered ${response.status}.`);
    if (response.ok) throw new Error("The upload succeeded with the object store stopped.");
  } finally {
    compose(["start", "rustfs"]);
  }
}

const dashboard = JSON.parse(readFileSync(join(root, "infra", "grafana", "kibootia.json"), "utf8"));
const series = (expr) =>
  JSON.parse(inTelemetry("--get", "http://localhost:9090/api/v1/query", "--data-urlencode", `query=${expr}`));

try {
  compose(["up", "-d", "--wait", "backend"], { withOverride: true });
  await withSignIn(async (login) => {
    await refusedByRateLimit(login);
    await failedByStorage(login);
  });
  // The purge holds its lock for a minute, so one run succeeds and, a minute later, one finds the table gone.
  await sleep(20);
  sql("RENAME TABLE role TO role_away");
  try {
    await sleep(75);
  } finally {
    sql("RENAME TABLE role_away TO role");
  }

  const wanted = [
    "kibootia_authorization_decisions_total",
    "kibootia_events_failed",
    "kibootia_keycloak_calls_milliseconds_count",
    "kibootia_storage_errors_total",
    "kibootia_ratelimit_rejections_total",
    "kibootia_retention_removed_total",
    "kibootia_retention_failures_total",
  ];
  // Metrics are exported once a minute, and a panel that shows a rate or an increase needs two exports of a counter: one
  // that has only just appeared is present while its panel is still empty. So both are waited for together.
  let missing = wanted;
  let panels = [];
  const empty = () => panels.filter((panel) => panel.status !== "success" || panel.count === 0);
  for (let attempt = 0; attempt < 24 && (attempt === 0 || missing.length > 0 || empty().length > 0); attempt += 1) {
    await sleep(10);
    missing = wanted.filter((name) => !(series(name).data?.result?.length > 0));
    panels = dashboard.panels.map((panel) => {
      const answer = series(panel.targets[0].expr);
      return { title: panel.title, status: answer.status, count: answer.data?.result?.length ?? 0 };
    });
  }
  for (const name of wanted) console.log(`${missing.includes(name) ? "MISSING" : "present"}  ${name}`);
  for (const panel of panels) console.log(`${panel.title}: ${panel.status}, ${panel.count} series`);

  const loaded = JSON.parse(inTelemetry("http://localhost:3000/api/search?query=Kibootia"));
  console.log(`Grafana dashboards: ${loaded.map((entry) => entry.title).join(", ") || "none"}`);

  if (missing.length > 0 || empty().length > 0 || !loaded.some((entry) => entry.uid === dashboard.uid)) {
    console.error("Not every metric reaches the dashboard.");
    process.exitCode = 1;
  }
} finally {
  compose(["up", "-d", "--wait", "backend"]);
}
