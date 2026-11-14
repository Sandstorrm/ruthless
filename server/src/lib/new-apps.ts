// New apps (schema/MERGE.md, "New apps"): what an app gets the first time the policy sees it.
//
// The Guard applies the same rule in memory to apps the Server has not seen yet (core `NewApps.kt`). The Server writes
// the result into the shared policy, so from then on the app is an ordinary row of the app list.
import type { Db } from "@/db";
import { listApps, type InstalledApp } from "./apps";
import { getSharedPolicy, setSharedPolicy } from "./policies";
import { withSharedLevel } from "./policy-levels";
import type { Rule, SharedPolicy } from "./merge";
import type { SharedPolicyInput } from "./validate";

export type NewLevel = "blocked" | "allowed" | "always";

/** A system app with no launcher icon: the ones the System apps filter reveals. They start as Always, never Blocked. */
export const isHiddenSystem = (a: Pick<InstalledApp, "launchable" | "system">) => a.system && !a.launchable;

/** What an app gets when it is new. */
export function newAppLevel(shared: SharedPolicy, app: Pick<InstalledApp, "launchable" | "system">): NewLevel {
  return isHiddenSystem(app) ? "always" : (shared.newApps?.access ?? "blocked");
}

/** The apps in [inventory] the policy has not decided on yet. Nothing is new while `knownApps` is absent. */
export function findNewApps(shared: SharedPolicy, inventory: InstalledApp[]): InstalledApp[] {
  if (shared.knownApps === undefined) return [];
  const known = new Set([...shared.knownApps, ...(shared.apps ?? [])]);
  return inventory.filter((a) => !known.has(a.id));
}

const sortDays = (days: number[]) => [...new Set(days)].sort((a, b) => a - b);

/** The rules a new app's timer template becomes: its limit, and one schedule per window. */
export function newAppRules(shared: SharedPolicy, app: string): Rule[] {
  const t = shared.newApps?.timer;
  if (!t) return [];
  return [
    ...(t.limitMinutes !== undefined ? [{ id: `limit:${app}`, type: "daily_limit", params: { app, minutes: t.limitMinutes } }] : []),
    ...(t.windows ?? []).map((w, i) => ({ id: `window:${app}:new${i}`, type: "schedule", params: { app, mode: w.mode, days: sortDays(w.days), from: w.from, to: w.to } })),
  ];
}

/**
 * The shared policy with every new app in [inventory] decided, and everything in [inventory] known; null when nothing changes.
 * The first inventory the Server ever gets (`knownApps` absent) makes every app in it known, except hidden system apps,
 * which are decided like new ones (Always), so a policy that already holds the tablet's apps does not start blocking them.
 * `added` is how many apps were decided.
 */
export function applyNewApps(shared: SharedPolicy, inventory: InstalledApp[]): { policy: SharedPolicy; added: number } | null {
  const first = shared.knownApps === undefined;
  if (first && inventory.length === 0) return null;
  const listed = new Set(shared.apps ?? []);
  const fresh = first ? inventory.filter((a) => isHiddenSystem(a) && !listed.has(a.id)) : findNewApps(shared, inventory).filter((a) => !listed.has(a.id));

  const mode = shared.mode ?? "whitelist";
  let apps = shared.apps ?? [];
  let always = shared.alwaysOnApps ?? [];
  const ruleIds = new Set((shared.rules ?? []).map((r) => r.id));
  const rules = [...(shared.rules ?? [])];
  for (const a of fresh) {
    const level = newAppLevel(shared, a);
    const lists = withSharedLevel(mode, apps, always, [a.id], level);
    apps = lists.apps;
    // Only ever added to: an app already in alwaysOnApps keeps it (the Guard does the same).
    if (level === "always") always = lists.alwaysOnApps;
    if (!isHiddenSystem(a)) for (const r of newAppRules(shared, a.id)) if (!ruleIds.has(r.id)) { ruleIds.add(r.id); rules.push(r); }
  }

  const known = [...new Set([...(shared.knownApps ?? []), ...inventory.map((a) => a.id)])].sort();
  const next: SharedPolicy = { ...shared, knownApps: known };
  if (fresh.length > 0) {
    next.apps = apps;
    if (always.length > 0 || shared.alwaysOnApps) next.alwaysOnApps = always;
    if (rules.length > 0) next.rules = rules;
  }
  return JSON.stringify(next) === JSON.stringify(shared) ? null : { policy: next, added: fresh.length };
}

/** Looks at every app the devices reported and decides the new ones. Returns how many it decided. Bumps every bundle only when something changed. */
export function reconcileNewApps(db: Db): number {
  const result = applyNewApps(getSharedPolicy(db), listApps(db));
  if (!result) return 0;
  const { version: _v, ...doc } = result.policy;
  void _v;
  setSharedPolicy(db, doc as SharedPolicyInput);
  return result.added;
}
