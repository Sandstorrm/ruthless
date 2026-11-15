// What the Admin app's Timers card needs besides the numbers the devices report: the apps that can be granted, the daily
// limits in force, whether a grant can be sent and whether grants count towards limits. The panel's User page computes the
// same on the server; the app has no database, so `GET /api/admin/users/:id/timer-context` gives it.
import type { Db } from "@/db";
import { deviceCards } from "./panel";
import { getGrantsCount } from "./grant-settings";
import { listApps, policyApps } from "./apps";
import { mergePolicy } from "./merge";
import { getSharedPolicy, getUserPolicy } from "./policies";
import { timersFromRules } from "./timer-rules";

export interface UserTimerContext {
  /** Apps with an icon that the policy can name, by name. */
  apps: { id: string; label: string }[];
  /** Daily limit in minutes per app id, from the User's effective policy. */
  limits: Record<string, number>;
  /** At least one of the User's devices reports `timed_grants`. */
  canGrant: boolean;
  /** Whether time used under a grant counts towards a daily limit (Settings). */
  grantsCount: boolean;
}

/** Null when the User does not exist. */
export function userTimerContext(db: Db, userId: string): UserTimerContext | null {
  const policy = getUserPolicy(db, userId);
  if (!policy) return null;
  const effective = mergePolicy(getSharedPolicy(db), policy);
  const limits = Object.fromEntries(Object.entries(timersFromRules(effective.rules)).flatMap(([app, t]) => (t.limit === undefined ? [] : [[app, t.limit]])));
  const features = new Set(deviceCards(db, userId).flatMap((d) => d.features));
  return {
    apps: policyApps(listApps(db, userId)).filter((a) => a.launchable).map((a) => ({ id: a.id, label: a.label })),
    limits,
    canGrant: features.has("timed_grants"),
    grantsCount: getGrantsCount(db),
  };
}
