import { and, eq, isNull } from "drizzle-orm";
import { randomUUID } from "node:crypto";
import type { Db } from "@/db";
import type { DeviceIcon } from "./device-icons";
import { devices, tokens } from "@/db/schema";
import { hashToken, newToken } from "./tokens";

export const DEFAULT_PAIRING_MS = 24 * 60 * 60 * 1000;

/** Issues a one-time pairing token for a User. The plain token is returned once and never stored. */
export function createPairingToken(db: Db, userId: string, opts: { deviceName?: string; deviceIcon?: DeviceIcon; serial?: string; ttlMs?: number; now?: number } = {}) {
  const now = opts.now ?? Date.now();
  const pairingToken = newToken();
  const expiresAt = now + (opts.ttlMs ?? DEFAULT_PAIRING_MS);
  db.insert(tokens).values({
    kind: "pairing", hash: hashToken(pairingToken), userId, label: opts.deviceName ?? null, deviceIcon: opts.deviceIcon ?? null, serial: opts.serial ?? null, createdAt: now, expiresAt,
  }).run();
  return { pairingToken, expiresAt };
}

/** Trades a valid pairing token for a new device and its long-lived device token. */
export function pairDevice(db: Db, pairingToken: string, now = Date.now()) {
  return db.transaction((tx) => {
    const row = tx.select().from(tokens)
      .where(and(eq(tokens.hash, hashToken(pairingToken)), eq(tokens.kind, "pairing"), isNull(tokens.usedAt), isNull(tokens.revokedAt)))
      .get();
    if (!row || !row.userId || (row.expiresAt ?? Infinity) <= now) return null;
    const deviceId = randomUUID();
    const deviceToken = newToken();
    tx.insert(devices).values({ id: deviceId, userId: row.userId, name: row.label ?? "Device", icon: row.deviceIcon ?? "tablet", serial: row.serial, pairedAt: now }).run();
    tx.update(tokens).set({ usedAt: now, deviceId }).where(eq(tokens.id, row.id)).run();
    tx.insert(tokens).values({ kind: "device", hash: hashToken(deviceToken), userId: row.userId, deviceId, createdAt: now }).run();
    return { deviceId, userId: row.userId, deviceToken };
  });
}
