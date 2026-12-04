import { expect, test, type BrowserContext, type Page } from "@playwright/test";

import {
  adminPassword,
  ADMIN_USERNAME,
  expectNoAccessibilityViolations,
  expectNoToasts,
  freshEmail,
  signIn,
} from "./support";

test.skip(!adminPassword, "DEMO_ADMIN_PASSWORD is not set; run 'pnpm bootstrap' or export it");

/**
 * Roles with a period, suspension and the "why" question (milestone 9), against the real stack. The application as
 * shipped declares no kind of place and the switch is off, so every role here is for the whole organization; roles at
 * places are proved by the backend tests, which declare their own kinds.
 */
test.describe.configure({ mode: "serial" });

const roleName = `Auditors ${Date.now().toString(36)}`;
const invitee = freshEmail("assignee");
const permission = "access.roles.view";

let administrator: BrowserContext;
let admin: Page;
let userPage: string;

test.beforeAll(async ({ browser }) => {
  administrator = await browser.newContext();
  admin = await administrator.newPage();
});

test.afterAll(async () => {
  await administrator.close();
});

const row = () => admin.getByTestId("assignment-row").filter({ hasText: roleName });

async function giveRole(startsAt?: string) {
  const form = admin.getByRole("form", { name: "Add a role" });
  await form.getByLabel("Role").selectOption({ label: roleName });
  await form.getByLabel("Starts (optional)").fill(startsAt ?? "");
  await form.getByRole("button", { name: "Add role" }).click();
  await expect(row()).toHaveCount(1);
}

async function explain() {
  const form = admin.getByRole("form", { name: "Explain a permission" });
  await form.getByLabel("Permission").selectOption(permission);
  await form.getByRole("button", { name: "Explain" }).click();
}

test("the Places screen says that places are switched off", async () => {
  await signIn(admin, ADMIN_USERNAME, adminPassword!);
  await expect(admin.getByTestId("signed-in")).toBeVisible();

  await admin.getByRole("link", { name: "Administration" }).click();
  await admin.getByRole("navigation", { name: "Administration" }).getByRole("link", { name: "Places" }).click();
  await expect(admin.getByRole("heading", { name: "Places", level: 1 })).toBeVisible();
  await expect(admin.getByText("Places are switched off in this installation.")).toBeVisible();
  await expectNoAccessibilityViolations(admin);
});

test("gives a role that starts later, which does not count yet and says so", async () => {
  await admin.goto("/admin/roles/new");
  await admin.getByLabel("Name").fill(roleName);
  await admin.getByRole("checkbox", { name: /View roles/ }).check();
  await admin.getByRole("button", { name: "Create role" }).click();
  await expect(admin).toHaveURL(/\/admin\/roles\/[0-9a-f-]{36}$/);

  await admin.goto("/admin/users");
  await admin.getByRole("button", { name: "Invite user" }).click();
  await admin.getByLabel("Email address").fill(invitee);
  await admin.getByRole("button", { name: "Send invitation" }).click();
  await expect(admin.getByText(`Invitation sent to ${invitee}`)).toBeVisible();

  await admin.goto("/admin/users");
  await admin.getByLabel("Search").fill(invitee);
  await admin.getByRole("button", { name: "Search" }).click();
  const found = admin.getByTestId("user-row").filter({ hasText: invitee });
  await expect(found).toHaveCount(1);
  await found.getByRole("link").click();
  await expect(admin).toHaveURL(/\/admin\/users\/[0-9a-f-]{36}$/);
  userPage = admin.url();

  await giveRole("2099-01-01T09:00");
  await expect(row()).toContainText("not active");
  await explain();
  await expect(admin.getByRole("status").filter({ hasText: roleName })).toContainText("has not started yet");
  await expectNoToasts(admin);
  await expectNoAccessibilityViolations(admin);
});

test("gives the role from now on, suspends it, resumes it and removes it", async () => {
  await admin.goto(userPage);
  await admin.getByRole("button", { name: `Remove ${roleName}, Whole organization` }).click();
  await expect(row()).toHaveCount(0);

  await giveRole();
  await expect(row().getByText("active", { exact: true })).toBeVisible();
  await explain();
  const answer = admin.getByRole("status").filter({ hasText: roleName });
  await expect(answer).toContainText("counts here");

  await admin.getByRole("button", { name: `Suspend ${roleName}, Whole organization` }).click();
  await expect(row().getByText("suspended", { exact: true })).toBeVisible();
  // A fresh load asks again; the answer follows the suspension.
  await admin.reload();
  await explain();
  await expect(admin.getByRole("status").filter({ hasText: roleName })).toContainText("is suspended");

  await admin.getByRole("button", { name: `Resume ${roleName}, Whole organization` }).click();
  await expect(row().getByText("active", { exact: true })).toBeVisible();
  await admin.getByRole("button", { name: `Remove ${roleName}, Whole organization` }).click();
  await expect(row()).toHaveCount(0);
});
