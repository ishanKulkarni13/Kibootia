// A request-throughput baseline for a local stack (milestone 5.1, R-15): how many requests per second the API answers,
// and how long they take, for the demo user. It is for comparing one change with another on the same machine, not a
// statement about production.
//
//   node scripts/throughput-baseline.mjs
//
// Passwords come from .env (or ENV_FILE). Run it only against a local or throwaway stack.
import { cpus, totalmem } from "node:os";

import { api, setting, withSignIn } from "./lib/local-stack.mjs";

const seconds = Number(process.env.SECONDS_PER_PATH ?? 30);
const concurrency = Number(process.env.CONCURRENCY ?? 20);
const paths = ["/api/v1/me", "/api/v1/notes"];

await withSignIn(async (login) => {
  console.log(
    `Machine: ${cpus().length} x ${cpus()[0].model.trim()}, ${Math.round(totalmem() / 2 ** 30)} GiB. ` +
      `${concurrency} callers, ${seconds} s per path.`,
  );
  for (const path of paths) {
    const headers = { authorization: `Bearer ${await login("demo", setting("DEMO_USER_PASSWORD"))}` };
    const first = await fetch(api + path, { headers });
    await first.arrayBuffer();
    if (!first.ok) throw new Error(`${path} answered ${first.status}`);
    const times = [];
    let failed = 0;
    const until = Date.now() + seconds * 1000;
    await Promise.all(
      Array.from({ length: concurrency }, async () => {
        while (Date.now() < until) {
          const start = performance.now();
          const response = await fetch(api + path, { headers });
          await response.arrayBuffer();
          if (response.ok) times.push(performance.now() - start);
          else failed += 1;
        }
      }),
    );
    times.sort((a, b) => a - b);
    const at = (share) => times[Math.min(times.length - 1, Math.floor(share * times.length))].toFixed(1);
    console.log(
      `${path}: ${Math.round(times.length / seconds)} requests/s, ` +
        `p50 ${at(0.5)} ms, p95 ${at(0.95)} ms, p99 ${at(0.99)} ms, ${failed} failed`,
    );
  }
});
