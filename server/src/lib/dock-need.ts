// What a tablet that a Dock can see needs next. The Dock reports facts; the decision is made here so the panel and the
// setup check agree. Pure, so the panel's client code can use it too.

/** The Guard's package, and so the start of its Device Owner component. */
export const GUARD_PACKAGE = "me.sandstorm.ruthless.guard";

export type TabletNeed =
  | "allow" // USB debugging is waiting for "Allow" on the tablet's screen.
  | "no_debugging" // Plugged in, but USB debugging is off (or blocked), so adb cannot see it.
  | "adb_blocked" // USB debugging is on, but the Dock's adb does not list the tablet (another adb server holds it).
  | "offline"
  | "busy" // The Dock is setting it up now.
  | "set_up" // The Guard is already Device Owner.
  | "foreign_owner" // Another app is Device Owner, so only a factory reset helps.
  | "accounts" // Accounts are signed in; Android refuses a Device Owner until they are removed.
  | "reprovision" // The Server knows this tablet but the Guard is gone from it (wiped).
  | "new";

export interface TabletFacts {
  state: "device" | "unauthorized" | "offline" | "no_debugging" | "adb_blocked";
  accounts: number | null;
  deviceOwner: string | null;
  busy: string | null;
  /** The device the Server paired with this tablet's serial, if it did and it was not removed. */
  known: { id: string; name: string; userId: string } | null;
}

export function tabletNeed(t: TabletFacts): TabletNeed {
  if (t.state === "unauthorized") return "allow";
  if (t.state === "no_debugging") return "no_debugging";
  if (t.state === "adb_blocked") return "adb_blocked";
  if (t.state === "offline") return "offline";
  if (t.busy) return "busy";
  if (t.deviceOwner) return t.deviceOwner.startsWith(`${GUARD_PACKAGE}/`) ? "set_up" : "foreign_owner";
  if ((t.accounts ?? 0) > 0) return "accounts";
  return t.known ? "reprovision" : "new";
}

/**
 * Whether a tablet a Dock sees still has to be shown on Home. Home never hides a tablet that is detected but not yet a
 * device of a User: it stays until it is paired, and then it is on its User's card. Only a tablet whose Guard is set up
 * and paired is left to the User's card.
 */
export const showOnHome = (t: { need: TabletNeed; known: unknown }) => !(t.need === "set_up" && t.known);

/** The needs that a setup can start from. */
export const canSetUp = (need: TabletNeed) => need === "new" || need === "reprovision";

/** The words the panel shows for each need. */
export const NEED_TEXT: Record<TabletNeed, string> = {
  allow: "Waiting for you to allow USB debugging on the tablet's screen.",
  no_debugging: "Plugged in, but USB debugging is off. Turn it on in Settings → Developer options, then unplug and replug the tablet.",
  adb_blocked: "Plugged in with USB debugging on, but the Dock's adb cannot see it. Another adb server on the Dock's computer may hold it: run adb kill-server there, then unplug and replug the tablet.",
  offline: "The tablet is attached but not answering. Unplug it and plug it in again.",
  busy: "Setting up.",
  set_up: "The Guard is already set up here.",
  foreign_owner: "Another app is already Device Owner. A factory reset is needed.",
  accounts: "Accounts are signed in. Remove them (or factory reset) so the Guard can become Device Owner.",
  reprovision: "Known to the Server, but the Guard is gone. Set it up again.",
  new: "A new tablet. Ready to set up.",
};
