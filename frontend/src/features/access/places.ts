"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { browserApi, unwrap } from "@/lib/api/client";
import type { components } from "@/lib/api/schema.gen";

/** A place inside the organization where roles can apply, such as a department. The API calls it a scope. */
export type Place = components["schemas"]["ScopeResponse"];
export type PlaceCatalogue = components["schemas"]["ScopeCatalogueResponse"];
export type Assignment = components["schemas"]["AssignmentResponse"];

/** A place and how deep it lies, 0 being directly under the organization. */
export type PlacedPlace = Place & { depth: number };

export function usePlaceCatalogue(enabled = true) {
  return useQuery({
    queryKey: ["place-catalogue"],
    queryFn: async () => unwrap(await browserApi().GET("/api/v1/scopes/types")),
    enabled,
    staleTime: 5 * 60_000,
  });
}

async function childrenOf(parentId: string | undefined, depth: number): Promise<PlacedPlace[]> {
  const children = unwrap(
    await browserApi().GET("/api/v1/scopes", { params: { query: parentId ? { parentId } : {} } }),
  );
  const below = await Promise.all(
    children.map(async (child) => [{ ...child, depth }, ...(await childrenOf(child.id, depth + 1))]),
  );
  return below.flat();
}

/**
 * Every place, each one followed by what lies in it. One request per place, which suits the size of an organization
 * chart that people edit by hand; a very large tree would need a screen that loads it level by level.
 */
export function usePlaces(enabled = true) {
  return useQuery({ queryKey: ["places"], queryFn: () => childrenOf(undefined, 0), enabled });
}

function useRefresh() {
  const client = useQueryClient();
  return () =>
    Promise.all(
      ["places", "assignments", "explanation", "user-roles", "users", "audit"].map((key) =>
        client.invalidateQueries({ queryKey: [key] }),
      ),
    );
}

export function useCreatePlace() {
  const refresh = useRefresh();
  return useMutation({
    mutationFn: async (body: { parentId?: string; type: string; name: string; inheritsFromAbove: boolean }) =>
      unwrap(await browserApi().POST("/api/v1/scopes", { body })),
    onSuccess: refresh,
  });
}

export function useChangePlace() {
  const refresh = useRefresh();
  return useMutation({
    mutationFn: async (place: Place) =>
      unwrap(
        await browserApi().PUT("/api/v1/scopes/{id}", {
          params: { path: { id: place.id } },
          body: {
            version: place.version,
            name: place.name,
            parentId: place.parentId,
            inheritsFromAbove: place.inheritsFromAbove,
          },
        }),
      ),
    onSuccess: refresh,
  });
}

export function useDeletePlace() {
  const refresh = useRefresh();
  return useMutation({
    mutationFn: async (id: string) => unwrap(await browserApi().DELETE("/api/v1/scopes/{id}", { params: { path: { id } } })),
    onSuccess: refresh,
  });
}

export function useAssignments(userId: string) {
  return useQuery({
    queryKey: ["assignments", userId],
    queryFn: async () =>
      unwrap(await browserApi().GET("/api/v1/users/{userId}/assignments", { params: { path: { userId } } })),
  });
}

export function useAddAssignment(userId: string) {
  const refresh = useRefresh();
  return useMutation({
    mutationFn: async (body: { roleId: string; scopeId?: string; validFrom?: string; validUntil?: string }) =>
      unwrap(await browserApi().POST("/api/v1/users/{userId}/assignments", { params: { path: { userId } }, body })),
    onSuccess: refresh,
  });
}

export function useChangeAssignment() {
  const refresh = useRefresh();
  return useMutation({
    mutationFn: async ({ id, ...body }: { id: string; validFrom?: string; validUntil?: string; suspended: boolean }) =>
      unwrap(await browserApi().PUT("/api/v1/assignments/{id}", { params: { path: { id } }, body })),
    onSuccess: refresh,
  });
}

export function useRemoveAssignment() {
  const refresh = useRefresh();
  return useMutation({
    mutationFn: async (id: string) =>
      unwrap(await browserApi().DELETE("/api/v1/assignments/{id}", { params: { path: { id } } })),
    onSuccess: refresh,
  });
}

export function useExplanation(userId: string, question: { action: string; scopeId?: string } | null) {
  return useQuery({
    queryKey: ["explanation", userId, question?.action, question?.scopeId],
    queryFn: async () =>
      unwrap(
        await browserApi().GET("/api/v1/users/{userId}/access", {
          params: { path: { userId }, query: { action: question!.action, scopeId: question!.scopeId } },
        }),
      ),
    enabled: question !== null,
  });
}
