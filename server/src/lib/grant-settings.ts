// Whether time used under a timed grant counts towards daily limits (schema/RULES.md). A setting for every User, sent to Guards in the policy bundle.
import type { Db } from "@/db";
import { getSetting, setSetting } from "./settings";

export const GRANTS_COUNT_KEY = "grants_count_towards_limits";

/** On unless it was switched off. */
export function getGrantsCount(db: Db): boolean {
  return getSetting(db, GRANTS_COUNT_KEY) !== "false";
}

export function setGrantsCount(db: Db, count: boolean): void {
  setSetting(db, GRANTS_COUNT_KEY, String(count));
}
