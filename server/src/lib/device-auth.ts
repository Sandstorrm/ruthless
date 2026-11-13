import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, tokens } from "@/db/schema";
import { completeRotation } from "./token-rotation";
import { bearer, hashToken } from "./tokens";

export interface DeviceIdentity {
  deviceId: string;
  userId: string;
}

/** Resolves the per-device bearer token and records that the device was seen. */
export function authenticateDevice(db: Db, req: Request, now = Date.now()): DeviceIdentity | null {
  const token = bearer(req);
  if (!token) return null;
  const row = db
    .select({ deviceId: devices.id, userId: devices.userId, tokenId: tokens.id, label: tokens.label, usedAt: tokens.usedAt })
    .from(tokens)
    .innerJoin(devices, eq(devices.id, tokens.deviceId))
    .where(and(eq(tokens.hash, hashToken(token)), eq(tokens.kind, "device"), isNull(tokens.revokedAt)))
    .get();
  if (!row) return null;
  db.update(devices).set({ lastSeenAt: now }).where(eq(devices.id, row.deviceId)).run();
  completeRotation(db, { id: row.tokenId, label: row.label, usedAt: row.usedAt, deviceId: row.deviceId }, now);
  return { deviceId: row.deviceId, userId: row.userId };
}
