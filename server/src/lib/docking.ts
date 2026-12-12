// Docking (spec: Features > Docking). The Server decides: a Dock reports which tablets it sees charging, the Server
// keeps how long each has been docked, checks each docking rule at its deadline and gives a penalty for the next
// counting day when the tablet was not docked. The Guard only applies what it is handed (RULES.md, "docking").
import { randomUUID } from "node:crypto";
import { and, desc, eq, gte, isNull, lt } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, dockingChecks, penalties } from "@/db/schema";
import type { components } from "@/generated/schema";
import { alertDockingMissed } from "./alerts";
import { mergePolicy, type Rule } from "./merge";
import { onlineDockIds, dockedTablets } from "./panel";
import { requestSync } from "./live";
import { bumpUserBundle, getSharedPolicy, getUserPolicy } from "./policies";
import { serverLog } from "./remove-device";
import { addDays, dayKeyAt, getTimeZone, latestAt, localParts, ymdString, type Ymd } from "./zone-time";

type S = components["schemas"];
export type DockingParams = S["DockingParams"];
export type Penalty = S["Penalty"];

/** A tablet that the Dock stops seeing for less than this still counts as docked the whole time (a USB hiccup, a Dock restart). */
export const DOCK_GAP_MS = 2 * 60 * 1000;
/** A deadline is only checked within this long after it was due. Later (the Server was down) it is skipped rather than judged on old data. */
export const CHECK_LATE_MS = 2 * 60 * 60 * 1000;
const KEEP_DAYS = 90;

/** The docking rules that apply to a User: shared and own, merged. Rules with params that do not read are left out. */
export function dockingRulesFor(db: Db, userId: string): { id: string; params: DockingParams; resetTime: string }[] {
  const user = getUserPolicy(db, userId);
  if (!user) return [];
  const policy = mergePolicy(getSharedPolicy(db), user);
  return policy.rules.filter((r) => r.type === "docking").flatMap((r) => {
    const params = readDockingParams(r);
    return params ? [{ id: r.id, params, resetTime: policy.dailyResetTime }] : [];
  });
}

export function readDockingParams(r: Rule): DockingParams | null {
  const p = r.params as Partial<DockingParams>;
  if (typeof p.deadline !== "string" || !/^([01]\d|2[0-3]):[0-5]\d$/.test(p.deadline)) return null;
  if (!p.penalty || typeof p.penalty !== "object" || typeof p.penalty.type !== "string") return null;
  return { deadline: p.deadline, penalty: p.penalty, ...(typeof p.durationMinutes === "number" && { durationMinutes: p.durationMinutes }) };
}

/**
 * Brings each device's docked state in line with what the online Docks report: docked from the first time a Dock sees its
 * tablet charging, until a Dock has not seen it for [DOCK_GAP_MS]. With no Dock online nothing is known, so nothing changes.
 * A change gives the User a new bundle version and tells the device, because its Guard shows the Play Store and allows
 * installs while it is docked. Returns how many devices changed.
 */
export function syncDocked(db: Db, now = Date.now()): number {
  const seen = dockedTablets(db, now);
  const anyOnline = onlineDockIds(db, now).size > 0;
  let changed = 0;
  for (const d of db.select().from(devices).where(and(isNull(devices.removedAt))).all()) {
    if (!d.serial) continue;
    const here = seen.has(d.serial);
    let set: Partial<typeof devices.$inferInsert> | null = null;
    if (here) {
      if (d.dockedSince === null) set = { dockedSince: now, undockedSince: null };
      else if (d.undockedSince !== null) set = { undockedSince: null }; // Back before the gap ran out: the stay goes on.
    } else if (anyOnline && d.dockedSince !== null) {
      if (d.undockedSince === null) set = { undockedSince: now };
      else if (now - d.undockedSince >= DOCK_GAP_MS) set = { dockedSince: null, undockedSince: null };
    }
    if (!set) continue;
    db.update(devices).set(set).where(eq(devices.id, d.id)).run();
    if ((set.dockedSince !== undefined && (set.dockedSince === null) !== (d.dockedSince === null))) {
      changed++;
      bumpUserBundle(db, d.userId);
      requestSync(db, d.id);
    }
  }
  return changed;
}

export type DockingResult = "docked" | "missed" | "not_checked";

/**
 * Checks every docking rule whose deadline (plus the stay it asks for) has passed and was not checked yet, once per device
 * and deadline. Docked means: an online Dock sees the tablet charging now, and has seen it docked since at or before the
 * deadline. With no Dock online, or a device no Dock ever set up (no serial), nothing can be judged: `not_checked`, no penalty.
 * A miss gives the rule's penalty for the next counting day. Returns what was decided.
 */
export function checkDocking(db: Db, now = Date.now()): { deviceId: string; ruleId: string; result: DockingResult }[] {
  const zone = getTimeZone(db);
  const live = dockedTablets(db, now);
  const anyOnline = onlineDockIds(db, now).size > 0;
  const out: { deviceId: string; ruleId: string; result: DockingResult }[] = [];
  for (const d of db.select().from(devices).where(and(isNull(devices.removedAt), eq(devices.dockingEnabled, true))).all()) {
    if (d.removalRequestedAt !== null) continue;
    for (const rule of dockingRulesFor(db, d.userId)) {
      const stay = (rule.params.durationMinutes ?? 0) * 60_000;
      const deadlineAt = latestAt(now - stay, zone, rule.params.deadline);
      const dueAt = deadlineAt + stay;
      if (now - dueAt > CHECK_LATE_MS) continue;
      if (d.pairedAt > deadlineAt) continue; // Paired after the deadline: nothing was asked of it yet.
      const done = db.select().from(dockingChecks).where(and(eq(dockingChecks.deviceId, d.id), eq(dockingChecks.ruleId, rule.id), eq(dockingChecks.deadlineAt, deadlineAt))).get();
      if (done) continue;
      let result: DockingResult;
      let reason: string | undefined;
      if (!anyOnline) { result = "not_checked"; reason = "no Dock was online"; }
      else if (!d.serial) { result = "not_checked"; reason = "the device is not linked to a device a Dock knows"; }
      else result = live.has(d.serial) && d.dockedSince !== null && d.dockedSince <= deadlineAt ? "docked" : "missed";
      db.insert(dockingChecks).values({ deviceId: d.id, ruleId: rule.id, deadlineAt, result, checkedAt: now }).run();
      serverLog(db, d.id, "docking_checked", { ruleId: rule.id, result, deadlineAt, ...(stay > 0 && { stayMinutes: stay / 60_000 }), ...(reason && { reason }) }, now);
      if (result === "missed") {
        const penalty = givePenalty(db, d, rule, deadlineAt, zone, now);
        alertDockingMissed(db, d.id, { id: rule.id, deadline: rule.params.deadline }, deadlineAt, penalty, now);
      }
      out.push({ deviceId: d.id, ruleId: rule.id, result });
    }
  }
  return out;
}

/** Gives the rule's penalty for the next counting day. Returns what was given, or null when the rule gives none. */
function givePenalty(db: Db, d: typeof devices.$inferSelect, rule: { id: string; params: DockingParams; resetTime: string }, deadlineAt: number, zone: string, now: number): { type: "subtract_time" | "restricted_day"; minutes?: number; day: string } | null {
  const action = rule.params.penalty;
  const type = action.type === "subtract_time" || action.type === "restricted_day" ? action.type : null;
  const minutes = typeof (action.params as { minutes?: unknown } | undefined)?.minutes === "number" ? (action.params as { minutes: number }).minutes : null;
  if (!type || (type === "subtract_time" && (minutes === null || minutes < 1))) return null;
  // The next counting day: the one after the day the deadline was in.
  const [y, m, dd] = dayKeyAt(deadlineAt, zone, rule.resetTime).split("-").map(Number);
  const day = ymdString(addDays({ y, m, d: dd }, 1));
  const id = randomUUID();
  db.insert(penalties).values({ id, deviceId: d.id, day, type, minutes: type === "subtract_time" ? minutes : null, ruleId: rule.id, deadlineAt, createdAt: now }).run();
  serverLog(db, d.id, "penalty_given", { penaltyId: id, type, ...(minutes !== null && type === "subtract_time" && { minutes }), day, ruleId: rule.id }, now);
  bumpUserBundle(db, d.userId);
  requestSync(db, d.id);
  return { type, ...(type === "subtract_time" && minutes !== null && { minutes }), day };
}

/** The recent penalties of a device, for its policy answer. Older days cannot matter any more. */
export function penaltiesFor(db: Db, deviceId: string, now = Date.now()): Penalty[] {
  const zone = getTimeZone(db);
  const cutoff = ymdString(addDays(localParts(now, zone) as Ymd, -3));
  return db.select().from(penalties).where(and(eq(penalties.deviceId, deviceId), gte(penalties.day, cutoff))).orderBy(penalties.day, penalties.createdAt).all()
    .map((p) => ({ id: p.id, day: p.day, type: p.type, ...(p.minutes !== null && { minutes: p.minutes }) }));
}

/** Takes a penalty back (the admin's call: a mistake, or a tablet that was on a different charger). Returns false when it does not exist. */
export function cancelPenalty(db: Db, penaltyId: string, now = Date.now()): boolean {
  const p = db.select().from(penalties).where(eq(penalties.id, penaltyId)).get();
  if (!p) return false;
  const d = db.select().from(devices).where(eq(devices.id, p.deviceId)).get();
  db.delete(penalties).where(eq(penalties.id, penaltyId)).run();
  if (d) {
    serverLog(db, d.id, "penalty_cancelled", { penaltyId, type: p.type, day: p.day }, now);
    bumpUserBundle(db, d.userId);
    requestSync(db, d.id);
  }
  return true;
}

/** What the panel shows for a device: its docked state, the latest checks and the penalties still ahead or running. */
export function dockingStatus(db: Db, deviceId: string, now = Date.now()) {
  const d = db.select().from(devices).where(eq(devices.id, deviceId)).get();
  if (!d) return null;
  const checks = db.select().from(dockingChecks).where(eq(dockingChecks.deviceId, deviceId)).orderBy(desc(dockingChecks.deadlineAt)).limit(5).all();
  return {
    deviceId, enabled: d.dockingEnabled, dockedSince: d.dockedSince,
    checks: checks.map((c) => ({ ruleId: c.ruleId, deadlineAt: c.deadlineAt, result: c.result, checkedAt: c.checkedAt })),
    penalties: penaltiesFor(db, deviceId, now),
  };
}

/** Switches docking rules on or off for one device. Returns false when the device is unknown. */
export function setDockingEnabled(db: Db, deviceId: string, enabled: boolean): boolean {
  return db.update(devices).set({ dockingEnabled: enabled }).where(and(eq(devices.id, deviceId), isNull(devices.removedAt))).run().changes > 0;
}

/** Retention: checks and penalties older than [KEEP_DAYS] days. Returns how many rows went. */
export function deleteOldDocking(db: Db, now = Date.now()): number {
  const cutoff = now - KEEP_DAYS * 24 * 60 * 60 * 1000;
  return db.delete(dockingChecks).where(lt(dockingChecks.checkedAt, cutoff)).run().changes + db.delete(penalties).where(lt(penalties.createdAt, cutoff)).run().changes;
}
