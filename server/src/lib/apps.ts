import { and, eq, inArray, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { deviceApps, devices } from "@/db/schema";
import type { components } from "@/generated/schema";
import { isNeverBlocked } from "./protected-apps";

export type InstalledApp = components["schemas"]["InstalledApp"];

/** Replaces what a device has reported. Duplicate ids keep the last one. */
export function replaceDeviceApps(db: Db, deviceId: string, apps: InstalledApp[]): void {
  const unique = [...new Map(apps.map((a) => [a.id, a])).values()];
  db.transaction((tx) => {
    tx.delete(deviceApps).where(eq(deviceApps.deviceId, deviceId)).run();
    // SQLite caps bound variables per statement, so insert in chunks.
    for (let i = 0; i < unique.length; i += 100) {
      tx.insert(deviceApps).values(unique.slice(i, i + 100).map((a) => ({ deviceId, appId: a.id, label: a.label || a.id, launchable: a.launchable, system: a.system, installedAt: a.installedAt ?? null }))).run();
    }
  });
}

/** The apps the panel lets someone set a level or a timer for: `apps` without the ones the Guard never blocks. */
export function policyApps(apps: InstalledApp[]): InstalledApp[] {
  return apps.filter((a) => !isNeverBlocked(a.id));
}

/** The union of the apps reported by a User's devices, by name. With no `userId`, every device. */
export function listApps(db: Db, userId?: string): InstalledApp[] {
  const ids = userId ? db.select({ id: devices.id }).from(devices).where(and(eq(devices.userId, userId), isNull(devices.removedAt))).all().map((d) => d.id) : undefined;
  if (ids && ids.length === 0) return [];
  const rows = ids ? db.select().from(deviceApps).where(inArray(deviceApps.deviceId, ids)).all() : db.select().from(deviceApps).all();
  const byId = new Map<string, InstalledApp>();
  for (const r of rows) {
    const prev = byId.get(r.appId);
    // An app counts as launchable if any device shows an icon for it, and as installed when the latest device got it.
    const installedAt = Math.max(prev?.installedAt ?? -1, r.installedAt ?? -1);
    byId.set(r.appId, { id: r.appId, label: r.label, launchable: (prev?.launchable ?? false) || r.launchable, system: r.system, ...(installedAt >= 0 && { installedAt }) });
  }
  return [...byId.values()].sort((a, b) => a.label.localeCompare(b.label) || a.id.localeCompare(b.id));
}
