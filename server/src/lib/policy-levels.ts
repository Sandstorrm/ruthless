// How the policy editor's per-app selector maps onto the stored policy documents (schema/MERGE.md).
//
// Shared policy: Blocked, Allowed or Always. Which list "allowed" means being in depends on the mode (the
// whitelist lists allowed apps, the blacklist lists blocked ones), and Always also puts the app in `alwaysOnApps`.
//
// A User: Default, Allow, Block or Always. Default follows the shared policy for both access and always-on.
// A User's own `alwaysOnApps` replaces the shared list as a whole, so it is written only when the User's choices
// make it differ from the shared list; otherwise the User keeps following it.

export type SharedLevel = "blocked" | "allowed" | "always";
export type UserLevel = "default" | "allow" | "block" | "always";

const toggle = (list: string[], id: string, on: boolean) => (on ? (list.includes(id) ? list : [...list, id]) : list.filter((x) => x !== id));
const sameSet = (a: string[], b: string[]) => a.length === b.length && a.every((id) => b.includes(id));

export function sharedLevelOf(mode: "whitelist" | "blacklist", listed: string[], alwaysOn: string[], id: string): SharedLevel {
  const allowed = mode === "whitelist" ? listed.includes(id) : !listed.includes(id);
  return !allowed ? "blocked" : alwaysOn.includes(id) ? "always" : "allowed";
}

/** The two shared lists after setting these apps to `level`. */
export function withSharedLevel(mode: "whitelist" | "blacklist", listed: string[], alwaysOn: string[], ids: string[], level: SharedLevel) {
  let apps = listed;
  let always = alwaysOn;
  for (const id of ids) {
    const allowed = level !== "blocked";
    apps = toggle(apps, id, mode === "whitelist" ? allowed : !allowed);
    always = toggle(always, id, level === "always");
  }
  return { apps, alwaysOnApps: always };
}

interface UserLists {
  whitelist?: string[];
  blacklist?: string[];
  alwaysOnApps?: string[];
}

/** Only apps with a choice other than Default have an entry. */
export function userLevelsFrom(user: UserLists, sharedAlways: string[]): Record<string, UserLevel> {
  const levels: Record<string, UserLevel> = {};
  const white = user.whitelist ?? [];
  const black = user.blacklist ?? [];
  const own = user.alwaysOnApps;
  for (const id of new Set([...white, ...black, ...(own ?? [])])) {
    const shared = sharedAlways.includes(id);
    const allowed = white.includes(id);
    const always = own ? own.includes(id) : shared;
    if (black.includes(id)) levels[id] = "block";
    else if (allowed) levels[id] = always ? "always" : "allow";
    else if (own && !own.includes(id) && shared) levels[id] = "allow";
    else if (own && own.includes(id) && !shared) levels[id] = "always";
  }
  return levels;
}

/** The lists to save for these choices, in a stable order. */
export function userDocFrom(levels: Record<string, UserLevel>, sharedAlways: string[]) {
  const ids = Object.keys(levels).sort();
  const whitelist = ids.filter((id) => levels[id] === "allow" || levels[id] === "always");
  const blacklist = ids.filter((id) => levels[id] === "block");
  const level = (id: string): UserLevel => levels[id] ?? "default";
  const resolved = [...new Set([...sharedAlways, ...ids])].filter((id) => level(id) === "always" || (level(id) === "default" && sharedAlways.includes(id))).sort();
  return { whitelist, blacklist, alwaysOnApps: sameSet(resolved, sharedAlways) ? undefined : resolved };
}

type AppRow = { id: string; label: string; launchable: boolean; system: boolean };

/**
 * Rows for ids the policy names but this list's apps do not include. An app another device has reported keeps its real
 * flags, so it follows the System apps filter like any other. An id nobody ever reported has no known icon, so it counts
 * as a system app with no icon (what the Server adds to Always itself) and only shows while System apps is on.
 */
export function unlistedRows(ids: string[], known: AppRow[], elsewhere: AppRow[]): (AppRow & { unknown?: true })[] {
  const have = new Set(known.map((a) => a.id));
  const other = new Map(elsewhere.map((a) => [a.id, a]));
  return [...new Set(ids)].filter((id) => !have.has(id)).map((id) => other.get(id) ?? { id, label: id, launchable: false, system: true, unknown: true as const });
}
