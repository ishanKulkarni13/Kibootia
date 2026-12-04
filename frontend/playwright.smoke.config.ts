import { defineConfig, devices } from "@playwright/test";

/**
 * The browser part of the deployment rehearsal (deploy/rehearsal/run.sh), against the production Compose file under the
 * names kibootia.test and auth.kibootia.test on this machine. The proxy's certificate there is self-signed.
 */
export default defineConfig({
  testDir: "tests/smoke",
  fullyParallel: false,
  workers: 1,
  timeout: 120_000,
  // No retry: the steps create people and data, and a second run would meet them again.
  retries: 0,
  reporter: process.env.CI ? [["github"], ["html", { open: "never" }]] : "list",
  expect: { timeout: 30_000 },
  use: {
    baseURL: "https://kibootia.test",
    ignoreHTTPSErrors: true,
    trace: "retain-on-failure",
    launchOptions: {
      args: ["--host-resolver-rules=MAP kibootia.test 127.0.0.1, MAP auth.kibootia.test 127.0.0.1"],
    },
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
});
