import { expect, test, type BrowserContext, type Page } from "@playwright/test";

import { mailTo, makeImage, NEW_PASSWORD } from "../e2e/support";

/**
 * The deployment rehearsal in a browser (deploy/rehearsal/run.sh), run twice: `first` on the new installation and
 * `restored` after its data was removed and a backup put back. Both passes use the same people and the same stamp.
 */
test.describe.configure({ mode: "serial" });

const phase = process.env.SMOKE_PHASE;
const stamp = process.env.SMOKE_STAMP ?? "";
const adminEmail = process.env.SMOKE_ADMIN_EMAIL ?? "";
const adminPassword = process.env.SMOKE_ADMIN_PASSWORD ?? "";
const invitee = `invitee.${stamp}@kibootia.test`;
const noteTitle = `Rehearsal ${stamp}`;
const AUTH = "https://auth.kibootia.test/realms/kibootia/";

let context: BrowserContext;
let page: Page;

test.beforeAll(async ({ browser }) => {
  expect(adminEmail && adminPassword && stamp, "run this through deploy/rehearsal/run.sh").toBeTruthy();
  context = await browser.newContext({ ignoreHTTPSErrors: true });
  page = await context.newPage();
});

test.afterAll(async () => {
  await context.close();
});

/** Signs in through Keycloak's page on its public address. */
async function signIn(target: Page, username: string, password: string) {
  await target.goto("/");
  await target.getByRole("link", { name: "Sign in" }).click();
  await expect(target).toHaveURL(new RegExp(`^${AUTH}`));
  await target.locator("#username").fill(username);
  await target.locator("#password").fill(password);
  await target.locator("#kc-login").click();
  await expect(target.getByTestId("signed-in")).toBeVisible();
}

async function expectPhoto(target: Page) {
  await expect
    .poll(() =>
      target
        .getByRole("img", { name: "Your photo" })
        .locator("img")
        .evaluate((image: HTMLImageElement) => (image.complete ? image.naturalWidth : 0)),
    )
    .toBe(256);
}

test("the first administrator signs in, with cookies only HTTPS may carry", async () => {
  await signIn(page, adminEmail, adminPassword);
  await expect(page.getByRole("link", { name: "Administration" })).toBeVisible();

  const session = (await context.cookies("https://kibootia.test")).filter((cookie) => cookie.name.startsWith("__Host-"));
  expect(session.length).toBeGreaterThan(0);
  for (const cookie of session) expect(cookie).toMatchObject({ secure: true, httpOnly: true });
});

test("a note and a photo are stored", async () => {
  test.skip(phase !== "first");

  await page.goto("/notes/new");
  await page.getByLabel("Title").fill(noteTitle);
  await page.getByLabel("Text").fill("Written before the backup.");
  await page.getByRole("button", { name: "Create note" }).click();
  await expect(page.getByText("Note created")).toBeVisible();

  await page.goto("/profile");
  await page.getByTestId("avatar-input").setInputFiles({
    name: "photo.png",
    mimeType: "image/png",
    buffer: await makeImage(page, "image/png", 300, 300, "#2a7de1"),
  });
  await expect(page.getByText("Photo saved")).toBeVisible();
  await expectPhoto(page);
});

test("an invitation arrives by mail, and its link works through the proxy", async ({ browser }) => {
  test.skip(phase !== "first");

  await page.goto("/admin/users");
  await page.getByRole("button", { name: "Invite user" }).click();
  await page.getByLabel("Email address").fill(invitee);
  await page.getByRole("button", { name: "Send invitation" }).click();
  await expect(page.getByText(`Invitation sent to ${invitee}`)).toBeVisible();

  const guestContext = await browser.newContext({ ignoreHTTPSErrors: true });
  const guest = await guestContext.newPage();
  const mail = await mailTo(guest.request, invitee);
  const link = mail.text.split(/[\s<>"]+/).find((word) => word.startsWith(AUTH));
  expect(link, `a link to ${AUTH} in:\n${mail.text}`).toBeDefined();
  await guest.goto(link!);

  // Keycloak asks for a password and a name; the order and the confirmation page are Keycloak's.
  for (let step = 0; step < 5; step++) {
    const proceed = guest.getByRole("link", { name: /Click here to proceed/ });
    if (await proceed.isVisible()) {
      await proceed.click();
    } else if (await guest.locator("#password-new").isVisible()) {
      await guest.locator("#password-new").fill(NEW_PASSWORD);
      await guest.locator("#password-confirm").fill(NEW_PASSWORD);
      await guest.locator("input[type=submit], button[type=submit]").first().click();
    } else if (await guest.locator("#firstName").isVisible()) {
      await guest.locator("#firstName").fill("Ivy");
      await guest.locator("#lastName").fill("Invitee");
      await guest.locator("input[type=submit], button[type=submit]").first().click();
    } else {
      break;
    }
    await guest.waitForLoadState("networkidle");
  }
  await signIn(guest, invitee, NEW_PASSWORD);
  await guestContext.close();
});

test("after the restore the note, the photo and the invited person are there", async ({ browser }) => {
  test.skip(phase !== "restored");

  await page.goto("/notes");
  await expect(page.getByText(noteTitle)).toBeVisible();
  await page.goto("/profile");
  await expectPhoto(page);

  // Their password lives in Keycloak's database, their profile in Kibootia's: both came back, and agree.
  const guestContext = await browser.newContext({ ignoreHTTPSErrors: true });
  const guest = await guestContext.newPage();
  await signIn(guest, invitee, NEW_PASSWORD);
  await guest.goto("/profile");
  await expect(guest.getByTestId("profile").locator('[data-field="name"]')).toHaveText("Ivy Invitee");
  await guestContext.close();
});
