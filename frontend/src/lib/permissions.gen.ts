// Generated from backend/permissions.json by `pnpm --filter kibootia-frontend api:generate`. Do not edit.

/** Every permission a role can be given, by the names the backend declares. */
export const PERMISSION = {
  ACCESS_ROLES_ASSIGN: "access.roles.assign",
  ACCESS_ROLES_MANAGE: "access.roles.manage",
  ACCESS_ROLES_VIEW: "access.roles.view",
  ACCESS_SCOPES_MANAGE: "access.scopes.manage",
  ACCESS_SCOPES_VIEW: "access.scopes.view",
  AUDIT_ENTRIES_VIEW: "audit.entries.view",
  AUDIT_FAILED_EVENTS_RETRY: "audit.failed-events.retry",
  AUDIT_FAILED_EVENTS_VIEW: "audit.failed-events.view",
  IDENTITY_PROFILES_VIEW: "identity.profiles.view",
  IDENTITY_USERS_DELETE: "identity.users.delete",
  IDENTITY_USERS_DISABLE: "identity.users.disable",
  IDENTITY_USERS_ERASE: "identity.users.erase",
  IDENTITY_USERS_INVITE: "identity.users.invite",
  IDENTITY_USERS_RESTORE: "identity.users.restore",
  NOTES_NOTES_CREATE: "notes.notes.create",
  NOTES_NOTES_DELETE: "notes.notes.delete",
  NOTES_NOTES_RESTORE: "notes.notes.restore",
  NOTES_NOTES_UPDATE: "notes.notes.update",
  NOTES_NOTES_VIEW: "notes.notes.view",
} as const;
