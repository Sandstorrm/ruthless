// The command queue: live actions for a device, acknowledged one by one (spec: Architecture > Command queue).
import { randomUUID } from "node:crypto";
import { and, asc, desc, eq, isNotNull, lt, lte, ne, sql } from "drizzle-orm";
import type { Db } from "@/db";
import { commands, devices, docks } from "@/db/schema";
import type { components } from "@/generated/schema";

export type Command = components["schemas"]["Command"];
export type CommandAck = components["schemas"]["CommandAck"];

/** The types the admin API may queue for a device. The Guard answers `rejected` to any it does not run. */
export const COMMAND_TYPES = ["sync_policy", "grant_app", "revoke_grant", "extend_grant", "screenshot", "find_it", "current_app"] as const;

const KEEP_DAYS = 90;

type Row = typeof commands.$inferSelect;

const toCommand = (r: Row): Command => ({
  id: r.id,
  type: r.type,
  issuedAt: r.issuedAt,
  ...(r.expiresAt !== null && { expiresAt: r.expiresAt }),
  ...(r.params !== null && { params: JSON.parse(r.params) }),
});

/** Queues a command for a device. Returns null when the device is unknown or removed. */
export function queueCommand(db: Db, deviceId: string, input: { type: string; params?: Record<string, unknown>; expiresAt?: number }, now = Date.now()): Command | null {
  const d = db.select({ removedAt: devices.removedAt }).from(devices).where(eq(devices.id, deviceId)).get();
  if (!d || d.removedAt !== null) return null;
  const row = {
    id: randomUUID(), deviceId, dockId: null, type: input.type, params: input.params ? JSON.stringify(input.params) : null,
    issuedAt: now, expiresAt: input.expiresAt ?? null, status: "pending" as const, ackedAt: null, detail: null,
  };
  db.insert(commands).values(row).run();
  return toCommand(row);
}

/** Marks pending commands past their `expiresAt` as expired, as the server's own ack. Returns how many. */
export function expireCommands(db: Db, now = Date.now()): number {
  return db.update(commands)
    .set({ status: "expired", ackedAt: now, detail: "Not acknowledged before it expired." })
    .where(and(eq(commands.status, "pending"), isNotNull(commands.expiresAt), lte(commands.expiresAt, now))).run().changes;
}

/** What the device still owes an ack for, oldest first. */
export function pendingCommands(db: Db, deviceId: string, now = Date.now()): Command[] {
  expireCommands(db, now);
  return db.select().from(commands).where(and(eq(commands.deviceId, deviceId), eq(commands.status, "pending")))
    .orderBy(asc(commands.issuedAt), sql`rowid`).all().map(toCommand);
}

/** Records a device's ack. The first ack wins; unknown ids, other devices' commands and repeats are ignored. */
export function recordAck(db: Db, deviceId: string, ack: CommandAck): boolean {
  return db.update(commands)
    .set({ status: ack.status, ackedAt: ack.ackedAt, detail: ack.detail ?? null })
    .where(and(eq(commands.id, ack.commandId), eq(commands.deviceId, deviceId), eq(commands.status, "pending"))).run().changes > 0;
}

/** The newest commands for a device, with their results. For the admin API. */
export function listCommands(db: Db, deviceId: string, limit = 50) {
  return db.select().from(commands).where(eq(commands.deviceId, deviceId)).orderBy(desc(commands.issuedAt), sql`rowid desc`).limit(limit).all()
    .map((r) => ({ ...toCommand(r), status: r.status, ackedAt: r.ackedAt, detail: r.detail }));
}

/** Queues a command for a Dock. Returns null when the Dock is unknown or revoked. */
export function queueDockCommand(db: Db, dockId: string, input: { type: string; params?: Record<string, unknown>; expiresAt?: number }, now = Date.now()): Command | null {
  const d = db.select({ revokedAt: docks.revokedAt }).from(docks).where(eq(docks.id, dockId)).get();
  if (!d || d.revokedAt !== null) return null;
  const row = {
    id: randomUUID(), deviceId: null, dockId, type: input.type, params: input.params ? JSON.stringify(input.params) : null,
    issuedAt: now, expiresAt: input.expiresAt ?? null, status: "pending" as const, ackedAt: null, detail: null,
  };
  db.insert(commands).values(row).run();
  return toCommand(row);
}

/** What the Dock still owes an ack for, oldest first. */
export function pendingDockCommands(db: Db, dockId: string, now = Date.now()): Command[] {
  expireCommands(db, now);
  return db.select().from(commands).where(and(eq(commands.dockId, dockId), eq(commands.status, "pending")))
    .orderBy(asc(commands.issuedAt), sql`rowid`).all().map(toCommand);
}

/** Records a Dock's ack. Like [recordAck], and also returns the command row when this ack is the one that counted. */
export function recordDockAck(db: Db, dockId: string, ack: CommandAck): (Command & { status: CommandAck["status"] }) | null {
  const changed = db.update(commands)
    .set({ status: ack.status, ackedAt: ack.ackedAt, detail: ack.detail ?? null })
    .where(and(eq(commands.id, ack.commandId), eq(commands.dockId, dockId), eq(commands.status, "pending"))).run().changes > 0;
  if (!changed) return null;
  const row = db.select().from(commands).where(eq(commands.id, ack.commandId)).get();
  return row ? { ...toCommand(row), status: ack.status } : null;
}

/** The newest commands for a Dock, with their results. For the admin API. */
export function listDockCommands(db: Db, dockId: string, limit = 50) {
  return db.select().from(commands).where(eq(commands.dockId, dockId)).orderBy(desc(commands.issuedAt), sql`rowid desc`).limit(limit).all()
    .map((r) => ({ ...toCommand(r), status: r.status, ackedAt: r.ackedAt, detail: r.detail }));
}

/** Drops finished commands after [KEEP_DAYS] days. Returns how many. */
export function deleteOldCommands(db: Db, now = Date.now()): number {
  return db.delete(commands).where(and(ne(commands.status, "pending"), isNotNull(commands.ackedAt), lt(commands.ackedAt, now - KEEP_DAYS * 24 * 60 * 60 * 1000))).run().changes;
}
