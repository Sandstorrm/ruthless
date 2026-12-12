// The addresses a Guard tries, in order (Settings > Server), kept in the settings table. `server-url.ts` has the pure parts, which the panel's
// browser code uses too.
import type { Db } from "@/db";
import { serverPublicKey } from "./server-key";
import { parseServerUrls, SERVER_URL_KEY, SERVER_URLS_KEY } from "./server-url";
import { deleteSetting, getSetting, setSetting } from "./settings";

/** The addresses in the order a Guard tries them. A Server that only ever had one has just `server_url`. */
export function getServerUrls(db: Db): string[] {
  const raw = getSetting(db, SERVER_URLS_KEY);
  if (raw) {
    try {
      const list = parseServerUrls(JSON.parse(raw));
      if (list && list.length > 0) return list;
    } catch {
      // Fall through to the single address.
    }
  }
  const one = getSetting(db, SERVER_URL_KEY);
  return one ? [one] : [];
}

/** Whether an address was ever saved. A list that was cleared counts too, so `adoptAddress` does not bring one back. */
export function serverUrlsChosen(db: Db): boolean {
  return getSetting(db, SERVER_URLS_KEY) !== undefined || getSetting(db, SERVER_URL_KEY) !== undefined;
}

/** Saves the list. The first address is also `server_url`, which the Dock and the older readers use. An empty list removes that and is kept as empty. */
export function setServerUrls(db: Db, urls: string[]): void {
  setSetting(db, SERVER_URLS_KEY, JSON.stringify(urls));
  if (urls.length === 0) deleteSetting(db, SERVER_URL_KEY);
  else setSetting(db, SERVER_URL_KEY, urls[0]!);
}

/** What a Dock hands a Guard besides a token: the first address (`serverUrl`), all of them and the Server's public key. */
export function serverTarget(db: Db, serverUrl: string): { serverUrl: string; serverUrls: string[]; serverKey: string } {
  const list = getServerUrls(db);
  return { serverUrl, serverUrls: list.length > 0 ? list : [serverUrl], serverKey: serverPublicKey(db) };
}
