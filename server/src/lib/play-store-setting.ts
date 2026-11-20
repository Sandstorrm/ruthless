// Whether a Play Store that the app lists block is unhidden while a tablet is docked with its screen off, so apps update overnight (schema/RULES.md, "Play Store"). A setting for every User, sent to Guards in the policy bundle.
import type { Db } from "@/db";
import { getSetting, setSetting } from "./settings";

export const PLAY_STORE_DOCKED_KEY = "play_store_while_docked";

/** On unless it was switched off. */
export function getPlayStoreWhileDocked(db: Db): boolean {
  return getSetting(db, PLAY_STORE_DOCKED_KEY) !== "false";
}

export function setPlayStoreWhileDocked(db: Db, on: boolean): void {
  setSetting(db, PLAY_STORE_DOCKED_KEY, String(on));
}
