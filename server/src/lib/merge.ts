// Implements schema/MERGE.md. The Kotlin implementation in android/core must behave identically.
import type { components } from "@/generated/schema";

type S = components["schemas"];
export type SharedPolicy = S["SharedPolicy"];
export type UserPolicy = S["UserPolicy"];
export type Rule = S["Rule"];
export type AppSettings = S["AppSettings"];
export type Restrictions = Required<S["Restrictions"]>;

export interface EffectivePolicy {
  mode: "whitelist" | "blacklist";
  apps: string[];
  blockedBehaviour: "hidden" | "greyed";
  /** What a new app gets (see `new-apps.ts`): the User's `access` and `timer` over the shared ones. */
  newApps: { access: "blocked" | "allowed" | "always"; timer?: S["NewAppsTimer"] };
  /** Apps already decided on. Absent: no app is new yet. Shared only. */
  knownApps?: string[];
  whitelist: string[];
  blacklist: string[];
  showSystemApps: boolean;
  /** What a timeout does (not whether one is on). */
  timeout: Required<S["TimeoutSettings"]>;
  alwaysOnApps: string[];
  appSettings: Record<string, AppSettings>;
  dailyResetTime: string;
  restrictions: Restrictions;
  /** Enabled rules only. Shared rules come first (replaced in place by a User rule with the same id), then User-only rules. */
  rules: Rule[];
}

export const RESTRICTION_DEFAULTS: Restrictions = {
  blockFactoryReset: true,
  blockSafeMode: true,
  blockAddUsers: true,
  blockUninstallAgent: true,
  blockUnknownSources: true,
  blockVpnChanges: true,
  blockDateTimeChanges: true,
  blockAccountChanges: true,
  blockInstalls: true,
  blockUserSwitching: true,
  allowUsbDebugging: true,
};

function mergeRules(shared: Rule[] = [], user: Rule[] = []): Rule[] {
  const byId = new Map(user.map((r) => [r.id, r]));
  const merged = shared.map((r) => byId.get(r.id) ?? r);
  const sharedIds = new Set(shared.map((r) => r.id));
  for (const r of user) if (!sharedIds.has(r.id)) merged.push(r);
  return merged.filter((r) => r.enabled !== false);
}

export const TIMEOUT_DEFAULTS: Required<S["TimeoutSettings"]> = { allow: "none", message: "", warnMinutes: 0 };

export function mergePolicy(shared: SharedPolicy, user: UserPolicy): EffectivePolicy {
  return {
    mode: shared.mode ?? "whitelist",
    apps: shared.apps ?? [],
    blockedBehaviour: shared.blockedBehaviour ?? "hidden",
    newApps: { access: user.newApps?.access ?? shared.newApps?.access ?? "blocked", ...((user.newApps?.timer ?? shared.newApps?.timer) && { timer: (user.newApps?.timer ?? shared.newApps?.timer)! }) },
    knownApps: shared.knownApps,
    whitelist: user.whitelist ?? [],
    blacklist: user.blacklist ?? [],
    showSystemApps: user.showSystemApps ?? shared.showSystemApps ?? false,
    timeout: { ...TIMEOUT_DEFAULTS, ...shared.timeout, ...user.timeout },
    alwaysOnApps: user.alwaysOnApps ?? shared.alwaysOnApps ?? [],
    appSettings: { ...shared.appSettings, ...user.appSettings },
    dailyResetTime: user.dailyResetTime ?? shared.dailyResetTime ?? "04:00",
    restrictions: { ...RESTRICTION_DEFAULTS, ...shared.restrictions, ...user.restrictions },
    rules: mergeRules(shared.rules, user.rules),
  };
}

/** Access for an app that is manageable (see `isManageable`). Always-on apps do not bypass this. */
export function appAccess(p: EffectivePolicy, app: string): "allowed" | "blocked" {
  if (p.blacklist.includes(app)) return "blocked";
  if (p.whitelist.includes(app)) return "allowed";
  const listed = p.apps.includes(app);
  return p.mode === "whitelist" ? (listed ? "allowed" : "blocked") : listed ? "blocked" : "allowed";
}

/** Apps with a launcher icon are always managed. Other system apps only when showSystemApps is on. */
export function isManageable(p: EffectivePolicy, app: { hasLauncherIcon: boolean; isSystem: boolean }): boolean {
  return app.hasLauncherIcon || (app.isSystem && p.showSystemApps);
}
