"use client";

import { useState } from "react";
import { toast } from "sonner";

import { ErrorAlert } from "@/components/ErrorAlert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import {
  type PlaceCatalogue,
  type PlacedPlace,
  useChangePlace,
  useCreatePlace,
  useDeletePlace,
  usePlaceCatalogue,
  usePlaces,
} from "@/features/access/places";
import { usePermissions } from "@/lib/permissions";
import { PERMISSION } from "@/lib/permissions.gen";

const selectClass = "h-9 rounded-md border bg-background px-2 text-sm";

/**
 * The tree of places roles can apply to. Needs access.scopes.view; changing it needs access.scopes.manage. The API
 * enforces both. Moving a place to another parent is done through the API.
 */
export function PlacesScreen() {
  const catalogue = usePlaceCatalogue();
  const places = usePlaces(catalogue.data?.enabled === true);

  return (
    <section aria-labelledby="places-heading" className="grid gap-4">
      <h1 id="places-heading" className="text-2xl font-semibold tracking-tight">
        Places
      </h1>
      <p className="max-w-prose text-sm text-muted-foreground">
        The parts of the organization, such as departments or projects. A role given at a place applies to what lies in it.
      </p>

      {catalogue.isError && <ErrorAlert error={catalogue.error} title="The places could not be loaded" />}
      {catalogue.data?.enabled === false && (
        <p>Places are switched off in this installation. Roles apply to the whole organization.</p>
      )}
      {places.isError && <ErrorAlert error={places.error} title="The places could not be loaded" />}
      {places.isFetching && !places.data && <Skeleton className="h-32 w-full" aria-label="Loading places" />}

      {catalogue.data?.enabled && places.data && <Tree catalogue={catalogue.data} places={places.data} />}
    </section>
  );
}

function Tree({ catalogue, places }: { catalogue: PlaceCatalogue; places: PlacedPlace[] }) {
  const { has } = usePermissions();
  const manage = has(PERMISSION.ACCESS_SCOPES_MANAGE);
  const change = useChangePlace();
  const remove = useDeletePlace();
  const label = (type: string) => catalogue.types.find((item) => item.name === type)?.description ?? type;
  const failure = change.error ?? remove.error;

  return (
    <>
      {places.length === 0 && <p>There are no places yet.</p>}
      <ul className="grid gap-1">
        {places.map((place) => (
          <li
            key={place.id}
            data-testid="place-row"
            className="flex flex-wrap items-center gap-2 rounded-md border px-3 py-2"
            style={{ marginInlineStart: `${place.depth * 1.5}rem` }}
          >
            <span className="font-medium">{place.name}</span>
            <span className="text-sm text-muted-foreground">{label(place.type)}</span>
            {!place.inheritsFromAbove && <Badge variant="secondary">cut off from above</Badge>}
            {manage && (
              <span className="ms-auto flex gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={change.isPending}
                  onClick={() => change.mutate({ ...place, inheritsFromAbove: !place.inheritsFromAbove })}
                >
                  {place.inheritsFromAbove ? `Cut off ${place.name}` : `Reconnect ${place.name}`}
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  disabled={remove.isPending}
                  onClick={() => remove.mutate(place.id, { onSuccess: () => toast.success("Place deleted") })}
                >
                  Delete {place.name}
                </Button>
              </span>
            )}
          </li>
        ))}
      </ul>
      {failure && <ErrorAlert error={failure} />}
      {manage && catalogue.types.length > 0 && <NewPlace catalogue={catalogue} places={places} />}
      {catalogue.types.length === 0 && (
        <p className="text-sm text-muted-foreground">No module declares a kind of place, so none can be created.</p>
      )}
    </>
  );
}

function NewPlace({ catalogue, places }: { catalogue: PlaceCatalogue; places: PlacedPlace[] }) {
  const create = useCreatePlace();
  const [name, setName] = useState("");
  const [parentId, setParentId] = useState("");
  const [type, setType] = useState(catalogue.types[0]!.name);
  const [inherits, setInherits] = useState(true);

  return (
    <form
      aria-label="New place"
      className="grid max-w-md gap-3"
      onSubmit={(event) => {
        event.preventDefault();
        create.mutate(
          { name, type, parentId: parentId || undefined, inheritsFromAbove: inherits },
          {
            onSuccess: () => {
              setName("");
              toast.success("Place created");
            },
          },
        );
      }}
    >
      <h2 className="text-lg font-semibold">New place</h2>
      <div className="grid gap-1">
        <Label htmlFor="place-name">Name</Label>
        <Input id="place-name" value={name} maxLength={120} required onChange={(event) => setName(event.target.value)} />
      </div>
      <div className="grid gap-1">
        <Label htmlFor="place-type">Kind</Label>
        <select id="place-type" className={selectClass} value={type} onChange={(event) => setType(event.target.value)}>
          {catalogue.types.map((item) => (
            <option key={item.name} value={item.name}>
              {item.description}
            </option>
          ))}
        </select>
      </div>
      <div className="grid gap-1">
        <Label htmlFor="place-parent">Lies in</Label>
        <select
          id="place-parent"
          className={selectClass}
          value={parentId}
          onChange={(event) => setParentId(event.target.value)}
        >
          <option value="">The organization</option>
          {places.map((place) => (
            <option key={place.id} value={place.id}>
              {"— ".repeat(place.depth)}
              {place.name}
            </option>
          ))}
        </select>
      </div>
      <div className="flex items-center gap-2">
        <Checkbox id="place-inherits" checked={inherits} onCheckedChange={(checked) => setInherits(checked === true)} />
        <Label htmlFor="place-inherits" className="font-normal">
          Roles given above apply here too
        </Label>
      </div>
      {create.isError && <ErrorAlert error={create.error} title="The place was not created" />}
      <div>
        <Button type="submit" disabled={create.isPending || !name.trim()}>
          Create place
        </Button>
      </div>
    </form>
  );
}
