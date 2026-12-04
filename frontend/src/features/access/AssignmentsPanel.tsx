"use client";

import { useState } from "react";
import { toast } from "sonner";

import { ErrorAlert } from "@/components/ErrorAlert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { usePermissionCatalogue, useRoles } from "@/features/access/api";
import {
  type Assignment,
  type PlacedPlace,
  useAddAssignment,
  useAssignments,
  useChangeAssignment,
  useExplanation,
  usePlaceCatalogue,
  usePlaces,
  useRemoveAssignment,
} from "@/features/access/places";
import { usePermissions } from "@/lib/permissions";
import { PERMISSION } from "@/lib/permissions.gen";

const selectClass = "h-9 rounded-md border bg-background px-2 text-sm";

const STATUS = {
  APPLIES: "counts here",
  DOES_NOT_REACH: "does not reach this place",
  NOT_STARTED: "has not started yet",
  ENDED: "has ended",
  SUSPENDED: "is suspended",
  SWITCHED_OFF: "places are switched off",
} as const;

/** What `datetime-local` gives, as the moment it means for the person typing. */
function moment(value: string): string | undefined {
  return value ? new Date(value).toISOString() : undefined;
}

const when = (value: string) => new Date(value).toLocaleString();

/**
 * Each role a user holds, where and for how long, with the means to add, suspend and remove one, and the question "why
 * can this person do that?". Anything the viewer may not change is refused by the API.
 */
export function AssignmentsPanel({ userId }: { userId: string }) {
  const catalogue = usePlaceCatalogue();
  const placesOn = catalogue.data?.enabled === true;
  const places = usePlaces(placesOn);
  const roles = useRoles();
  const assignments = useAssignments(userId);

  const failure = catalogue.error ?? places.error ?? roles.error ?? assignments.error;
  if (failure) return <ErrorAlert error={failure} title="The assignments could not be loaded" />;
  if (!catalogue.data || !roles.data || !assignments.data || (placesOn && !places.data)) {
    return <Skeleton className="h-24 w-full" aria-label="Loading assignments" />;
  }

  const tree = places.data ?? [];
  const placeName = (id: string) =>
    id === catalogue.data.rootId ? "Whole organization" : (tree.find((place) => place.id === id)?.name ?? "Another place");
  const roleName = (id: string) => roles.data.items.find((role) => role.id === id)?.name ?? "Unknown role";

  return (
    <div className="grid gap-5">
      <AssignmentList assignments={assignments.data} roleName={roleName} placeName={placeName} />
      <NewAssignment userId={userId} roles={roles.data.items} places={tree} placesOn={placesOn} />
      <Why userId={userId} places={tree} placesOn={placesOn} placeName={placeName} />
    </div>
  );
}

function AssignmentList({
  assignments,
  roleName,
  placeName,
}: {
  assignments: Assignment[];
  roleName: (id: string) => string;
  placeName: (id: string) => string;
}) {
  const { has } = usePermissions();
  const change = useChangeAssignment();
  const remove = useRemoveAssignment();
  const failure = change.error ?? remove.error;

  if (assignments.length === 0) return <p>This user holds no role.</p>;
  return (
    <div className="grid gap-2">
      <ul className="grid gap-1" aria-label="Assignments">
        {assignments.map((assignment) => {
          const what = `${roleName(assignment.roleId)}, ${placeName(assignment.scopeId)}`;
          return (
            <li
              key={assignment.id}
              data-testid="assignment-row"
              className="flex flex-wrap items-center gap-2 rounded-md border px-3 py-2"
            >
              <span className="font-medium">{roleName(assignment.roleId)}</span>
              <span>{placeName(assignment.scopeId)}</span>
              {assignment.validFrom && <span className="text-sm text-muted-foreground">from {when(assignment.validFrom)}</span>}
              {assignment.validUntil && (
                <span className="text-sm text-muted-foreground">until {when(assignment.validUntil)}</span>
              )}
              <Badge variant={assignment.active ? "outline" : "secondary"}>
                {assignment.suspended ? "suspended" : assignment.active ? "active" : "not active"}
              </Badge>
              {has(PERMISSION.ACCESS_ROLES_ASSIGN) && (
                <span className="ms-auto flex gap-2">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    aria-label={`${assignment.suspended ? "Resume" : "Suspend"} ${what}`}
                    disabled={change.isPending}
                    onClick={() =>
                      change.mutate({
                        id: assignment.id,
                        validFrom: assignment.validFrom,
                        validUntil: assignment.validUntil,
                        suspended: !assignment.suspended,
                      })
                    }
                  >
                    {assignment.suspended ? "Resume" : "Suspend"}
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    aria-label={`Remove ${what}`}
                    disabled={remove.isPending}
                    onClick={() => remove.mutate(assignment.id, { onSuccess: () => toast.success("Role removed") })}
                  >
                    Remove
                  </Button>
                </span>
              )}
            </li>
          );
        })}
      </ul>
      {failure && <ErrorAlert error={failure} />}
    </div>
  );
}

function PlaceSelect({
  id,
  value,
  places,
  onChange,
}: {
  id: string;
  value: string;
  places: PlacedPlace[];
  onChange: (value: string) => void;
}) {
  return (
    <select id={id} className={selectClass} value={value} onChange={(event) => onChange(event.target.value)}>
      <option value="">Whole organization</option>
      {places.map((place) => (
        <option key={place.id} value={place.id}>
          {"— ".repeat(place.depth)}
          {place.name}
        </option>
      ))}
    </select>
  );
}

function NewAssignment({
  userId,
  roles,
  places,
  placesOn,
}: {
  userId: string;
  roles: { id: string; name: string }[];
  places: PlacedPlace[];
  placesOn: boolean;
}) {
  const { has } = usePermissions();
  const add = useAddAssignment(userId);
  const [roleId, setRoleId] = useState("");
  const [scopeId, setScopeId] = useState("");
  const [from, setFrom] = useState("");
  const [until, setUntil] = useState("");

  if (!has(PERMISSION.ACCESS_ROLES_ASSIGN)) return null;
  return (
    <form
      aria-label="Add a role"
      className="flex flex-wrap items-end gap-3"
      onSubmit={(event) => {
        event.preventDefault();
        add.mutate(
          { roleId, scopeId: scopeId || undefined, validFrom: moment(from), validUntil: moment(until) },
          { onSuccess: () => toast.success("Role given") },
        );
      }}
    >
      <div className="grid gap-1">
        <Label htmlFor="assignment-role">Role</Label>
        <select
          id="assignment-role"
          className={selectClass}
          required
          value={roleId}
          onChange={(event) => setRoleId(event.target.value)}
        >
          <option value="">Choose a role</option>
          {roles.map((role) => (
            <option key={role.id} value={role.id}>
              {role.name}
            </option>
          ))}
        </select>
      </div>
      {placesOn && (
        <div className="grid gap-1">
          <Label htmlFor="assignment-place">Where</Label>
          <PlaceSelect id="assignment-place" value={scopeId} places={places} onChange={setScopeId} />
        </div>
      )}
      <div className="grid gap-1">
        <Label htmlFor="assignment-from">Starts (optional)</Label>
        <Input id="assignment-from" type="datetime-local" value={from} onChange={(event) => setFrom(event.target.value)} />
      </div>
      <div className="grid gap-1">
        <Label htmlFor="assignment-until">Ends (optional)</Label>
        <Input id="assignment-until" type="datetime-local" value={until} onChange={(event) => setUntil(event.target.value)} />
      </div>
      <Button type="submit" disabled={add.isPending || !roleId}>
        Add role
      </Button>
      {add.isError && <ErrorAlert error={add.error} title="The role was not given" />}
    </form>
  );
}

function Why({
  userId,
  places,
  placesOn,
  placeName,
}: {
  userId: string;
  places: PlacedPlace[];
  placesOn: boolean;
  placeName: (id: string) => string;
}) {
  const catalogue = usePermissionCatalogue();
  const [action, setAction] = useState("");
  const [scopeId, setScopeId] = useState("");
  const [question, setQuestion] = useState<{ action: string; scopeId?: string } | null>(null);
  const answer = useExplanation(userId, question);

  return (
    <div className="grid gap-3">
      <h3 className="font-semibold">Why can this person do something?</h3>
      <form
        aria-label="Explain a permission"
        className="flex flex-wrap items-end gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          setQuestion({ action, scopeId: scopeId || undefined });
        }}
      >
        <div className="grid gap-1">
          <Label htmlFor="why-action">Permission</Label>
          <select
            id="why-action"
            className={selectClass}
            required
            value={action}
            onChange={(event) => setAction(event.target.value)}
          >
            <option value="">Choose a permission</option>
            {catalogue.data?.permissions.map((permission) => (
              <option key={permission.name} value={permission.name}>
                {permission.name}
              </option>
            ))}
          </select>
        </div>
        {placesOn && (
          <div className="grid gap-1">
            <Label htmlFor="why-place">At</Label>
            <PlaceSelect id="why-place" value={scopeId} places={places} onChange={setScopeId} />
          </div>
        )}
        <Button type="submit" variant="outline" disabled={!action}>
          Explain
        </Button>
      </form>
      {catalogue.isError && <ErrorAlert error={catalogue.error} />}
      {answer.isError && <ErrorAlert error={answer.error} />}
      {answer.data && (
        <div role="status" className="grid gap-1 text-sm">
          {answer.data.sources.length === 0 ? (
            <p>No role of this user mentions {answer.data.action}.</p>
          ) : (
            <ul>
              {answer.data.sources.map((source) => (
                <li key={`${source.assignmentId}-${source.effect}-${source.reach}`}>
                  <strong>{source.roleName}</strong> ({placeName(source.scopeId)}) {source.effect === "DENY" ? "denies" : "allows"}{" "}
                  it
                  {source.reach === "all" ? "" : ` for records they are related to as ${source.reach.replace("relation:", "")}`}
                  : {STATUS[source.status]}.
                </li>
              ))}
            </ul>
          )}
          <p className="text-muted-foreground">
            This explains roles only. A disabled account, an unverified email or a policy can still refuse.
          </p>
        </div>
      )}
    </div>
  );
}
