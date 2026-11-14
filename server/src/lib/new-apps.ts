// New apps (schema/MERGE.md, "New apps"): what an app gets the first time the policy sees it.
//
// The Guard applies the same rule in memory to apps the Server has not seen yet (core `NewApps.kt`). The Server writes
// the result into the shared policy, so from then on the app is an ordinary row of the app list.
import type { Db } from "@/db";
import { users } from "@/db/schema";
import { listApps, type InstalledApp } from "./apps";
import { getSharedPolicy, getUserPolicy, setSharedPolicy, setUserPolicy } from "./policies";
import { userDocFrom, userLevelsFrom, withSharedLevel, type UserLevel } from "./policy-levels";
import type { Rule, SharedPolicy, UserPolicy } from "./merge";
import type { SharedPolicyInput, UserPolicyInput } from "./validate";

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
export function applyNewApps(shared: SharedPolicy, inventory: InstalledApp[]): { policy: SharedPolicy; added: number; fresh: InstalledApp[] } | null {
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
  return JSON.stringify(next) === JSON.stringify(shared) ? null : { policy: next, added: fresh.length, fresh };
}

const sameJson = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
const normWindows = (w: NonNullable<NonNullable<SharedPolicy["newApps"]>["timer"]>["windows"]) =>
  (w ?? []).map((x) => ({ mode: x.mode, days: sortDays(x.days), from: x.from, to: x.to }));

/** The rules that turn the shared template's rules for [app] into this User's template: a changed limit replaces the shared one (or switches it off), changed windows switch the shared ones off and add the User's. */
function userTimerRules(shared: SharedPolicy, user: UserPolicy, app: string): Rule[] {
  const own = user.newApps?.timer;
  if (own === undefined) return [];
  const out: Rule[] = [];
  const sharedLimit = shared.newApps?.timer?.limitMinutes;
  if (own.limitMinutes !== sharedLimit) {
    out.push(own.limitMinutes === undefined
      ? { id: `limit:${app}`, type: "daily_limit", enabled: false, params: { app, minutes: sharedLimit } }
      : { id: `limit:${app}`, type: "daily_limit", params: { app, minutes: own.limitMinutes } });
  }
  if (!sameJson(normWindows(own.windows), normWindows(shared.newApps?.timer?.windows))) {
    out.push(...newAppRules(shared, app).filter((r) => r.type === "schedule").map((r) => ({ ...r, enabled: false })));
    out.push(...(own.windows ?? []).map((w, i) => ({ id: `window:${app}:newu${i}`, type: "schedule", params: { app, mode: w.mode, days: sortDays(w.days), from: w.from, to: w.to } })));
  }
  return out;
}

/**
 * The User's policy with what the new apps [fresh] get for them written into their own lists and rules; null when nothing changes.
 * [before] and [after] are the shared policy around the decision. Only Users who differ from the shared result need anything:
 * those with their own `newApps`, and those with their own `alwaysOnApps` list (which does not follow the shared one).
 */
export function applyNewAppsToUser(before: SharedPolicy, after: SharedPolicy, user: UserPolicy, fresh: InstalledApp[]): UserPolicy | null {
  if (fresh.length === 0 || (!user.newApps && user.alwaysOnApps === undefined)) return null;
  const levels = userLevelsFrom(user, before.alwaysOnApps ?? []);
  const effective: SharedPolicy = { ...before, newApps: { access: user.newApps?.access ?? before.newApps?.access } };
  const rules = [...(user.rules ?? [])];
  const ruleIds = new Set(rules.map((r) => r.id));
  for (const a of fresh) {
    const shared = newAppLevel(before, a);
    const own = newAppLevel(effective, a);
    if (own !== shared) levels[a.id] = ({ allowed: "allow", blocked: "block", always: "always" } satisfies Record<NewLevel, UserLevel>)[own];
    if (!isHiddenSystem(a)) for (const r of userTimerRules(before, user, a.id)) if (!ruleIds.has(r.id)) { ruleIds.add(r.id); rules.push(r); }
  }
  const doc = userDocFrom(levels, after.alwaysOnApps ?? []);
  const next: UserPolicy = { ...user };
  if (doc.whitelist.length > 0 || user.whitelist) next.whitelist = doc.whitelist;
  if (doc.blacklist.length > 0 || user.blacklist) next.blacklist = doc.blacklist;
  if (doc.alwaysOnApps) next.alwaysOnApps = doc.alwaysOnApps;
  else delete next.alwaysOnApps;
  if (rules.length > 0) next.rules = rules;
  return sameJson(next, user) ? null : next;
}

/** Looks at every app the devices reported and decides the new ones, for the shared policy and for each User who differs from it. Returns how many apps it decided. Bumps bundles only when something changed. */
export function reconcileNewApps(db: Db): number {
  const before = getSharedPolicy(db);
  const result = applyNewApps(before, listApps(db));
  if (!result) return 0;
  const { version: _v, ...doc } = result.policy;
  void _v;
  setSharedPolicy(db, doc as SharedPolicyInput);
  const after = getSharedPolicy(db);
  for (const { id } of db.select({ id: users.id }).from(users).all()) {
    const user = getUserPolicy(db, id);
    const next = user && applyNewAppsToUser(before, after, user, result.fresh);
    if (!next) continue;
    const { version: _uv, ...userDoc } = next;
    void _uv;
    setUserPolicy(db, id, userDoc as UserPolicyInput);
  }
  return result.added;
}
