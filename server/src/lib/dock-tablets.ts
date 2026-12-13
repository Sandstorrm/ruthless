// The tablets each Dock can see, with what each needs (see dock-need.ts).
import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, dockTablets } from "@/db/schema";
import { tabletNeed, type TabletNeed } from "./dock-need";

export interface TabletCard {
  dockId: string;
  serial: string;
  adbSerial: string;
  state: "device" | "unauthorized" | "offline" | "no_debugging" | "adb_blocked";
  /** The name the tablet gives itself. */
  name: string | null;
  model: string | null;
  androidVersion: string | null;
  batteryPercent: number | null;
  charging: boolean | null;
  accounts: number | null;
  /** The type of each signed-in account (`com.google`), when the Dock said. Never the names. */
  accountTypes: string[] | null;
  guardVersion: number | null;
  busy: string | null;
  /** What a person still has to do on the device because the Dock could not, in words. */
  notice: string | null;
  need: TabletNeed;
  /** The device the Server pairs with this tablet, for "set up again". */
  known: { id: string; name: string; userId: string } | null;
  firstSeenAt: number;
}

/** The tablets one Dock (or all Docks) can see, each with what it needs. */
export function tabletCards(db: Db, dockId?: string): TabletCard[] {
  const rows = dockId ? db.select().from(dockTablets).where(eq(dockTablets.dockId, dockId)).all() : db.select().from(dockTablets).all();
  return rows.map((r) => {
    const device = db.select({ id: devices.id, name: devices.name, userId: devices.userId }).from(devices)
      .where(and(eq(devices.serial, r.serial), isNull(devices.removedAt))).get() ?? null;
    return {
      dockId: r.dockId, serial: r.serial, adbSerial: r.adbSerial, state: r.state, name: r.name, model: r.model, androidVersion: r.androidVersion,
      batteryPercent: r.batteryPercent, charging: r.charging, accounts: r.accounts, accountTypes: r.accountTypes ? (JSON.parse(r.accountTypes) as string[]) : null, guardVersion: r.guardVersion, busy: r.busy, notice: r.notice, known: device, firstSeenAt: r.firstSeenAt,
      need: tabletNeed({ state: r.state, accounts: r.accounts, deviceOwner: r.deviceOwner, busy: r.busy, known: device }),
    };
  }).sort((a, b) => a.firstSeenAt - b.firstSeenAt || a.serial.localeCompare(b.serial));
}
