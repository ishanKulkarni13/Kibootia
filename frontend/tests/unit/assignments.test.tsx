// @vitest-environment jsdom
import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";

import { AssignmentsPanel } from "@/features/access/AssignmentsPanel";
import { PlacesScreen } from "@/features/access/PlacesScreen";

import { json, meWith, renderScreen, stubApi } from "./ui";

const ROOT = "00000000-0000-7000-8000-000000000001";
const PHYSICS = "11111111-1111-7111-8111-111111111111";
const USER = "22222222-2222-7222-8222-222222222222";
const ROLE = "33333333-3333-7333-8333-333333333333";
const ASSIGNMENT = "44444444-4444-7444-8444-444444444444";

const catalogue = {
  enabled: true,
  rootId: ROOT,
  types: [{ name: "binders.department", description: "A department", parents: ["root"], inherits: true }],
};

const physics = { id: PHYSICS, type: "binders.department", name: "Physics", inheritsFromAbove: true, version: 0 };

const assignment = {
  id: ASSIGNMENT,
  userId: USER,
  roleId: ROLE,
  scopeId: PHYSICS,
  suspended: false,
  active: true,
  assignedAt: "2026-12-01T09:00:00Z",
  assignedBy: USER,
};

function api() {
  return stubApi((call) => {
    if (call.method !== "GET") return call.method === "DELETE" ? new Response(null, { status: 204 }) : json(assignment);
    if (call.path === "/api/v1/scopes/types") return json(catalogue);
    if (call.path === "/api/v1/scopes") return json(call.query.get("parentId") ? [] : [physics]);
    if (call.path === "/api/v1/roles") return json({ items: [{ id: ROLE, name: "Reader", grants: [] }] });
    if (call.path === "/api/v1/permissions") return json({ permissions: [] });
    return json([assignment]);
  });
}

const manager = meWith(["access.roles.view", "access.roles.assign", "access.scopes.view", "access.scopes.manage"]);
const viewer = meWith(["access.roles.view", "access.scopes.view"]);

describe("the assignments of a user (ADR 0073)", () => {
  it("names the role and the place of each one", async () => {
    api();
    renderScreen(<AssignmentsPanel userId={USER} />, viewer);

    const row = await screen.findByTestId("assignment-row");

    expect(within(row).getByText("Reader")).toBeInTheDocument();
    expect(within(row).getByText("Physics")).toBeInTheDocument();
    expect(within(row).getByText("active")).toBeInTheDocument();
    expect(screen.queryByRole("form", { name: "Add a role" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /remove/i })).not.toBeInTheDocument();
  });

  it("suspends the one that was chosen", async () => {
    const stub = api();
    renderScreen(<AssignmentsPanel userId={USER} />, manager);

    await userEvent.click(await screen.findByRole("button", { name: "Suspend Reader, Physics" }));

    await waitFor(() => expect(stub.calls.some((call) => call.method === "PUT")).toBe(true));
    expect(stub.calls.find((call) => call.method === "PUT")!.path).toBe(`/api/v1/assignments/${ASSIGNMENT}`);
  });
});

describe("the places screen", () => {
  it("offers no change to someone who may only look", async () => {
    api();
    renderScreen(<PlacesScreen />, viewer);

    expect(await screen.findByTestId("place-row")).toHaveTextContent("Physics");
    expect(screen.queryByRole("button", { name: /delete/i })).not.toBeInTheDocument();
  });
});
