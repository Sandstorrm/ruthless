"use client";
import { useRouter } from "next/navigation";
import { useEffect, useState, type CSSProperties } from "react";
import { AppIcon } from "@/app/app-icon";
import { DockLink } from "@/app/dock-link";
import { SaveBar, SearchField, Segmented, SwitchRow } from "@/app/controls";
import { Dropdown } from "@/app/dropdown";
import { EmptyState } from "@/app/empty-state";
import { Icon } from "@/app/icons";
import { PinRow, sendPinChoice, validPin, type PinMode } from "./pin-row";
import { useToast } from "@/app/toast";
import type { InstalledApp } from "@/lib/apps";
import { appShape } from "@/lib/app-shape";
import { isNeverBlocked } from "@/lib/protected-apps";
import { useLeaveGuard } from "@/app/leave-guard";
import { savePrefs } from "@/lib/prefs";
import { appAccess, mergePolicy, type SharedPolicy, type UserPolicy } from "@/lib/merge";
import { newWindowId, POLICY_SAVED, rulesFromTimers, timersFromRules, userRulesFromTimers, userTimersFromRules, type AppTimers, type UserAppTimers } from "@/lib/timer-rules";
import { rulesWithVolume, userRulesWithVolume, userVolumeFromRules, volumeFromRules, type UserVolume, type VolumeCap } from "@/lib/volume-rules";
import { dockingFromRules, rulesWithDocking, userDockingFromRules, userRulesWithDocking, type DockingConfig, type UserDocking } from "@/lib/docking-rules";
import { AppTimersDialog, summaryOf } from "./app-timers-dialog";
import { DataTable } from "./data-table";
import { DockingCard, type DockingSection } from "./docking-card";
import { SharedDocking, UserDockingSetting } from "./docking-settings";
import { SharedTimeout, timeoutDoc, UserTimeout, type TimeoutDoc } from "./timeout-settings";
import { SharedVolume, UserVolumeSetting } from "./volume-settings";
import { sharedLevelOf, unlistedRows, userDocFrom, userLevelsFrom, withSharedLevel, type SharedLevel, type UserLevel } from "@/lib/policy-levels";
import { JumpLink, useReopen } from "@/app/jump";
import { useLinger } from "@/app/linger";

type Props =
  | { scope: "shared"; initial: SharedPolicy; apps: InstalledApp[]; features: string[]; showPackages: boolean; pin: PinProps; noUsage?: string[] }
  | { scope: "user"; userId: string; initial: UserPolicy; shared: SharedPolicy; apps: InstalledApp[]; allApps: InstalledApp[]; features: string[]; showPackages: boolean; pin: PinProps; docking?: DockingSection; /** Devices a daily limit cannot work on until they have been on a Dock. */ noUsage?: string[] };

type PinProps = { scope: string; label: string; value?: string; hint: string };
type Row = InstalledApp & { unknown?: boolean };
type Tri = "inherit" | "on" | "off";
type Show = "all" | "recent" | "blocked" | "allowed" | "always";
type Restrictions = NonNullable<SharedPolicy["restrictions"]>;

/** `restrictions` with the two switches the editor owns set, or removed when a value is undefined. The other keys are kept as they are. */
function withRestrictions(restrictions: Restrictions | undefined, values: { blockInstalls?: boolean; blockUserSwitching?: boolean }): Restrictions | undefined {
  const { blockInstalls: _installs, blockUserSwitching: _switching, ...rest } = restrictions ?? {};
  void _installs;
  void _switching;
  const next = { ...rest, ...(values.blockInstalls !== undefined && { blockInstalls: values.blockInstalls }), ...(values.blockUserSwitching !== undefined && { blockUserSwitching: values.blockUserSwitching }) };
  return Object.keys(next).length ? next : undefined;
}

/** What a Default / On / Off choice saves: nothing for Default. */
const triValue = (t: Tri) => (t === "inherit" ? undefined : t === "on");
const triFrom = (v: boolean | undefined): Tri => (v === undefined ? "inherit" : v ? "on" : "off");

/** Shown with Block user switching. The Guard only manages its own Android user. */
const USER_SWITCHING_NOTE = "The Guard only manages its own Android user. Switching to another one, Guest above all, bypasses every restriction. Keep this on.";

const orUndefined = <T,>(list: T[]) => (list.length ? list : undefined);

/** The day an app was installed, in the viewer's own language. Only drawn after a filter is picked, so never on the server. */
const installDay = (ts: number) => new Date(ts).toLocaleDateString(undefined, { dateStyle: "medium" });

/** The one choice every app in the list has, or "mixed" when they differ (no segment is lit then). */
function commonLevel<L extends string>(levels: L[]): L | "mixed" {
  return levels.length > 0 && levels.every((l) => l === levels[0]) ? levels[0] : "mixed";
}

/** The outline the bulk row's icon morphs into on hover, like every app's own. */
const BULK_SHAPE = appShape("all shown apps");
const NEW_SHAPE = appShape("new apps");

type NewAccess = NonNullable<NonNullable<SharedPolicy["newApps"]>["access"]>;
type NewAppsTimer = NonNullable<NonNullable<SharedPolicy["newApps"]>["timer"]>;

/** The stored timer template as the timers dialog edits it (its windows get ids for the editor only). */
function timersFromNew(t: NewAppsTimer | undefined): AppTimers {
  return { ...(t?.limitMinutes !== undefined && { limit: t.limitMinutes }), windows: (t?.windows ?? []).map((w) => ({ ...w, id: newWindowId("new") })) };
}

/** A timers template as stored, or undefined when it sets no limit and no window. */
function timerDoc(timers: AppTimers): NewAppsTimer | undefined {
  return timers.limit === undefined && timers.windows.length === 0 ? undefined
    : { ...(timers.limit !== undefined && { limitMinutes: timers.limit }), ...(timers.windows.length > 0 && { windows: timers.windows.map(({ mode, days, from, to }) => ({ mode, days: [...days].sort((a, b) => a - b), from, to })) }) };
}

/** The `newApps` setting to store: nothing at all while it is Blocked with no timer, so an untouched policy stays as it was. */
function newAppsDoc(access: NewAccess, timers: AppTimers): SharedPolicy["newApps"] {
  const timer = timerDoc(timers);
  return access === "blocked" && !timer ? undefined : { access, ...(timer && { timer }) };
}

type UserNewLevel = "default" | "allow" | "block" | "always";
const USER_NEW_LEVELS: Record<NewAccess, UserNewLevel> = { blocked: "block", allowed: "allow", always: "always" };
const USER_NEW_ACCESS: Record<Exclude<UserNewLevel, "default">, NewAccess> = { block: "blocked", allow: "allowed", always: "always" };

/** A User's own `newApps`: only what they changed. A custom timer with nothing set is stored as `{}` (no limits), which is not the same as following the shared one. */
function userNewAppsDoc(level: UserNewLevel, timers: AppTimers | undefined): UserPolicy["newApps"] {
  if (level === "default" && timers === undefined) return undefined;
  return { ...(level !== "default" && { access: USER_NEW_ACCESS[level] }), ...(timers !== undefined && { timer: timerDoc(timers) ?? {} }) };
}

/** The app list's columns: App, Access (kept as wide as its buttons need), Timers. */
const APP_COLUMNS = (isShared: boolean) => [
  { label: "App", min: 140 },
  { label: isShared ? "Access" : "Access for this User", min: 280 },
  { label: "Timers", min: 110 },
];

/** What the bulk Timers dialog starts from each time it opens: nothing set. */
const NO_TIMERS: AppTimers = { windows: [] };
const NO_USER_TIMERS: UserAppTimers = { limit: { kind: "default" }, off: [], own: [] };

export function PolicyEditor(props: Props) {
  const router = useRouter();
  const toast = useToast();
  const isShared = props.scope === "shared";
  const initialShared = (isShared ? props.initial : (props as { shared: SharedPolicy }).shared) as SharedPolicy;
  const initialUser = (isShared ? { version: 0 } : props.initial) as UserPolicy;
  const sharedAlways = initialShared.alwaysOnApps ?? [];

  // Shared fields.
  const [mode, setMode] = useState(initialShared.mode ?? "whitelist");
  const [blockedBehaviour, setBlockedBehaviour] = useState(initialShared.blockedBehaviour ?? "hidden");
  const [listed, setListed] = useState(initialShared.apps ?? []);
  const [sharedAlwaysOn, setSharedAlwaysOn] = useState(sharedAlways);
  // What an app gets when it is new to the policy. Shared only, like the mode.
  const [newAccess, setNewAccess] = useState<NewAccess>(initialShared.newApps?.access ?? "blocked");
  const [newTimers, setNewTimers] = useState<AppTimers>(() => timersFromNew(initialShared.newApps?.timer));
  const [newTimersOpen, setNewTimersOpen] = useState(false);
  // A User's own choice for new apps: Default follows the shared policy, for the access and for the timer separately.
  const initialUserNewLevel: UserNewLevel = initialUser.newApps?.access ? USER_NEW_LEVELS[initialUser.newApps.access] : "default";
  const [userNewLevel, setUserNewLevel] = useState<UserNewLevel>(initialUserNewLevel);
  const [userNewTimers, setUserNewTimers] = useState<AppTimers | undefined>(() => (initialUser.newApps?.timer ? timersFromNew(initialUser.newApps.timer) : undefined));
  // User fields: one choice per app, and Default (no entry) follows the shared policy.
  const initialLevels = userLevelsFrom(initialUser, sharedAlways);
  const [levels, setLevels] = useState(initialLevels);
  const initialSystem: Tri = initialUser.showSystemApps === undefined ? "inherit" : initialUser.showSystemApps ? "on" : "off";
  // The System apps switch only says which rows to show, and it always starts off. The saved `showSystemApps` follows from the app levels (see below).
  const [showSystem, setShowSystem] = useState(false);
  // The offline PIN is written through its own endpoints, but it is edited and saved like everything else here.
  const savedPinMode: PinMode = isShared || props.pin.value ? "on" : "default";
  const savedPinDigits = props.pin.value ?? "";
  const [pinMode, setPinMode] = useState<PinMode>(savedPinMode);
  const [pinDigits, setPinDigits] = useState(savedPinDigits);
  const [pinTried, setPinTried] = useState(false);
  // Block installs is on unless a policy says otherwise.
  const initialSharedInstalls = initialShared.restrictions?.blockInstalls ?? true;
  const [sharedInstalls, setSharedInstalls] = useState(initialSharedInstalls);
  const initialUserInstalls: Tri = triFrom(initialUser.restrictions?.blockInstalls);
  const [userInstalls, setUserInstalls] = useState(initialUserInstalls);
  // Block user switching is on unless a policy says otherwise.
  const initialSharedSwitching = initialShared.restrictions?.blockUserSwitching ?? true;
  const [sharedSwitching, setSharedSwitching] = useState(initialSharedSwitching);
  const initialUserSwitching = triFrom(initialUser.restrictions?.blockUserSwitching);
  const [userSwitching, setUserSwitching] = useState(initialUserSwitching);

  // What a timeout does. A User's document holds only what differs from the shared one.
  const [sharedTimeout, setSharedTimeout] = useState<TimeoutDoc>(initialShared.timeout ?? {});
  const [userTimeout, setUserTimeout] = useState<TimeoutDoc>(initialUser.timeout ?? {});

  // Timers: limits and windows live in `rules`, the quick grant buttons in `appSettings`, the reset time on its own.
  const initialSharedRules = initialShared.rules ?? [];
  const initialUserRules = initialUser.rules ?? [];
  const [timers, setTimers] = useState(() => timersFromRules(initialSharedRules));
  const [userTimers, setUserTimers] = useState(() => userTimersFromRules(initialUserRules, initialSharedRules));
  const [sharedReset, setSharedReset] = useState(initialShared.dailyResetTime ?? "04:00");
  const [userReset, setUserReset] = useState<string | undefined>(initialUser.dailyResetTime);
  const [timersApp, setTimersApp] = useState<string | null>(null);
  // Bulk timers: a template edited in its own dialog, then written over the apps shown.
  const [bulkOpen, setBulkOpen] = useState(false);
  // Return, after a jump out of a timers popup: open the same one again.
  useReopen("timers", (was) => {
    if (was.app === "new") setNewTimersOpen(true);
    else if (was.app === "bulk") setBulkOpen(true);
    else setTimersApp(was.app);
  });
  const [bulkShared, setBulkShared] = useState<AppTimers>(NO_TIMERS);
  const [bulkUser, setBulkUser] = useState<UserAppTimers>(NO_USER_TIMERS);
  // The volume cap is one `volume_cap` rule, kept next to the timers in `rules`.
  const [sharedVolume, setSharedVolume] = useState<VolumeCap | undefined>(() => volumeFromRules(initialSharedRules));
  const [userVolume, setUserVolume] = useState<UserVolume>(() => userVolumeFromRules(initialUserRules, initialSharedRules));
  // The docking rule is one `docking` rule, kept in `rules` as well.
  const [sharedDocking, setSharedDocking] = useState<DockingConfig | undefined>(() => dockingFromRules(initialSharedRules));
  const [userDocking, setUserDocking] = useState<UserDocking>(() => userDockingFromRules(initialUserRules, initialSharedRules));

  // Display preference, kept in a cookie so the Logs page follows it too.
  const [showPackages, setShowPackages] = useState(props.showPackages);
  function changeShowPackages(on: boolean) {
    setShowPackages(on);
    savePrefs({ showPackages: on });
  }

  const [query, setQuery] = useState("");
  const [show, setShow] = useState<Show>("all");
  const [state, setState] = useState<"idle" | "saving" | "saved" | "error">("idle");
  const edit = <T,>(set: (v: T) => void) => (v: T) => { set(v); setState("idle"); };

  const supports = (cap: string) => props.features.length === 0 || props.features.includes(cap);
  const noneCan = isShared ? "No device can do this yet. Update the Guard app on your devices." : "None of this User's devices can do this yet. Update the Guard app on them.";
  /** Why a control is greyed out, in words beside it: a phone has no hover to show a tooltip. */
  const why = (cap: string) => (supports(cap) ? null : <span className="why">{noneCan}</span>);

  const sharedRules = rulesWithDocking(rulesWithVolume(rulesFromTimers(timers, initialSharedRules), sharedVolume), sharedDocking);
  const timerFields = isShared
    ? { rules: orUndefined(sharedRules), appSettings: initialShared.appSettings, dailyResetTime: sharedReset === (initialShared.dailyResetTime ?? "04:00") ? initialShared.dailyResetTime : sharedReset }
    : { rules: orUndefined(userRulesWithDocking(userRulesWithVolume(userRulesFromTimers(userTimers, initialUserRules, initialSharedRules), userVolume, initialSharedRules), userDocking, initialSharedRules)), appSettings: initialUser.appSettings, dailyResetTime: userReset };
  const draftSharedBase: SharedPolicy = {
    ...initialShared, mode, blockedBehaviour, apps: listed, alwaysOnApps: sharedAlwaysOn,
    newApps: isShared ? newAppsDoc(newAccess, newTimers) : initialShared.newApps,
    timeout: isShared ? timeoutDoc(sharedTimeout) : initialShared.timeout,
    restrictions: withRestrictions(initialShared.restrictions, { blockInstalls: sharedInstalls, blockUserSwitching: sharedSwitching }),
    ...(isShared ? timerFields : {}),
  };
  const userDoc = userDocFrom(levels, sharedAlways);
  const draftUserBase: UserPolicy = {
    ...initialUser, ...userDoc, newApps: userNewAppsDoc(userNewLevel, userNewTimers), timeout: timeoutDoc(userTimeout),
    restrictions: withRestrictions(initialUser.restrictions, { blockInstalls: triValue(userInstalls), blockUserSwitching: triValue(userSwitching) }),
    ...(isShared ? {} : timerFields),
  };
  // System apps with no icon are only managed while `showSystemApps` is on, so it is saved on when one of them has been
  // given a level other than Always, and left as it was until that changes. (They start as Always, which needs nothing.)
  const levelIn = (p: ReturnType<typeof mergePolicy>, id: string): SharedLevel => (appAccess(p, id) === "blocked" ? "blocked" : p.alwaysOnApps.includes(id) ? "always" : "allowed");
  const hiddenSystem = props.apps.filter((a) => !a.launchable && a.system).map((a) => a.id);
  const needsSystem = (p: ReturnType<typeof mergePolicy>) => hiddenSystem.some((id) => levelIn(p, id) !== "always");
  const needsSystemNow = needsSystem(mergePolicy(draftSharedBase, isShared ? { version: 0 } : draftUserBase));
  // The saved side goes through the same normalising as the draft (`userDocFrom`). Against the stored document it would differ
  // for a User whose lists the editor writes differently (an own Always entry the shared list does not allow), which showed
  // the Save bar from the start, and Discard could not clear it.
  const savedUserDoc = userDocFrom(initialLevels, sharedAlways);
  const needsSystemSaved = needsSystem(mergePolicy(initialShared, isShared ? initialUser : { ...initialUser, ...savedUserDoc }));
  const sharedSystem = needsSystemNow === needsSystemSaved ? initialShared.showSystemApps : needsSystemNow;
  // For a User, matching the shared policy clears their own value, so nothing stray is saved.
  const userSystem: Tri = needsSystemNow === needsSystemSaved ? initialSystem : needsSystemNow === (initialShared.showSystemApps ?? false) ? "inherit" : needsSystemNow ? "on" : "off";
  const draftShared: SharedPolicy = { ...draftSharedBase, showSystemApps: sharedSystem };
  const draftUser: UserPolicy = { ...draftUserBase, showSystemApps: userSystem === "inherit" ? undefined : userSystem === "on" };
  const effective = mergePolicy(draftShared, isShared ? { version: 0 } : draftUser);
  // What a User gets from Default: the shared policy as it is saved.
  const sharedNow = mergePolicy(initialShared, { version: 0 });

  // Unsaved means the draft differs from what is saved, so putting a change back removes the save bar.
  const sameSet = (a: string[], b: string[]) => a.length === b.length && a.every((id) => b.includes(id));
  // The saved timers go through the same conversion as the draft, so only a real difference counts.
  const savedTimerFields = isShared
    ? { rules: orUndefined(rulesWithDocking(rulesWithVolume(rulesFromTimers(timersFromRules(initialSharedRules), initialSharedRules), volumeFromRules(initialSharedRules)), dockingFromRules(initialSharedRules))), appSettings: initialShared.appSettings, dailyResetTime: initialShared.dailyResetTime }
    : { rules: orUndefined(userRulesWithDocking(userRulesWithVolume(userRulesFromTimers(userTimersFromRules(initialUserRules, initialSharedRules), initialUserRules, initialSharedRules), userVolumeFromRules(initialUserRules, initialSharedRules), initialSharedRules), userDockingFromRules(initialUserRules, initialSharedRules), initialSharedRules)), appSettings: initialUser.appSettings, dailyResetTime: initialUser.dailyResetTime };
  const timersChanged = JSON.stringify(timerFields) !== JSON.stringify(savedTimerFields);
  const newAppsChanged = isShared && JSON.stringify(newAppsDoc(newAccess, newTimers)) !== JSON.stringify(newAppsDoc(initialShared.newApps?.access ?? "blocked", timersFromNew(initialShared.newApps?.timer)));
  const timeoutChanged = JSON.stringify(timeoutDoc(isShared ? sharedTimeout : userTimeout)) !== JSON.stringify(timeoutDoc(isShared ? initialShared.timeout : initialUser.timeout));
  const policyChanged = timersChanged || newAppsChanged || timeoutChanged || (isShared
    ? mode !== (initialShared.mode ?? "whitelist") || blockedBehaviour !== (initialShared.blockedBehaviour ?? "hidden") || sharedSystem !== initialShared.showSystemApps || sharedInstalls !== initialSharedInstalls || sharedSwitching !== initialSharedSwitching
      || !sameSet(listed, initialShared.apps ?? []) || !sameSet(sharedAlwaysOn, sharedAlways)
    : JSON.stringify(userDoc) !== JSON.stringify(savedUserDoc) || JSON.stringify(userNewAppsDoc(userNewLevel, userNewTimers)) !== JSON.stringify(userNewAppsDoc(initialUserNewLevel, initialUser.newApps?.timer ? timersFromNew(initialUser.newApps.timer) : undefined)) || userSystem !== initialSystem || userInstalls !== initialUserInstalls || userSwitching !== initialUserSwitching);
  const pinChanged = pinMode !== savedPinMode || (pinMode === "on" && pinDigits !== savedPinDigits);
  const dirty = (policyChanged || pinChanged) && state !== "saved";

  // Leaving with edits not saved: closing or reloading the tab asks (the browser's own prompt), and so does a click on a link inside the panel.
  const leaveDialog = useLeaveGuard(dirty);

  function discard() {
    setMode(initialShared.mode ?? "whitelist");
    setBlockedBehaviour(initialShared.blockedBehaviour ?? "hidden");
    setListed(initialShared.apps ?? []);
    setSharedAlwaysOn(sharedAlways);
    setNewAccess(initialShared.newApps?.access ?? "blocked");
    setNewTimers(timersFromNew(initialShared.newApps?.timer));
    setUserNewLevel(initialUserNewLevel);
    setUserNewTimers(initialUser.newApps?.timer ? timersFromNew(initialUser.newApps.timer) : undefined);
    setLevels(initialLevels);
    setShowSystem(false);
    setPinMode(savedPinMode);
    setPinDigits(savedPinDigits);
    setPinTried(false);
    setSharedInstalls(initialSharedInstalls);
    setUserInstalls(initialUserInstalls);
    setSharedSwitching(initialSharedSwitching);
    setUserSwitching(initialUserSwitching);
    setTimers(timersFromRules(initialSharedRules));
    setUserTimers(userTimersFromRules(initialUserRules, initialSharedRules));
    setSharedVolume(volumeFromRules(initialSharedRules));
    setUserVolume(userVolumeFromRules(initialUserRules, initialSharedRules));
    setSharedDocking(dockingFromRules(initialSharedRules));
    setUserDocking(userDockingFromRules(initialUserRules, initialSharedRules));
    setSharedReset(initialShared.dailyResetTime ?? "04:00");
    setUserReset(initialUser.dailyResetTime);
    setSharedTimeout(initialShared.timeout ?? {});
    setUserTimeout(initialUser.timeout ?? {});
    setState("idle");
  }

  // The saved policy can change under an open editor without any edit of yours: the Server decides on apps a tablet just
  // reported (new apps, system apps with no icon), a Save is read back, or the page refreshes itself. The drafts above
  // were read once, so they would differ from the new saved policy and show the Save bar. While nothing is edited the
  // drafts follow the saved policy; with edits in progress they are kept (the bar is then true).
  const savedSig = JSON.stringify([props.initial, isShared ? null : initialShared, props.pin]);
  const [seen, setSeen] = useState({ sig: savedSig, dirty: false });
  if (seen.sig !== savedSig) {
    setSeen({ sig: savedSig, dirty: seen.dirty });
    if (!seen.dirty) discard();
  }
  useEffect(() => {
    setSeen((s) => (s.dirty === dirty ? s : { ...s, dirty }));
  }, [dirty]);

  // Ids the policy names that this list lacks (the Server adds every system app with no icon to Always, from any User's tablet).
  const unlisted = unlistedRows([...listed, ...sharedAlwaysOn, ...Object.keys(levels), ...sharedAlways].filter((id) => !isNeverBlocked(id)), props.apps, props.scope === "user" ? props.allApps : []);
  const q = query.trim().toLowerCase();
  // Apps named in the policy but never reported stay visible, so they can be removed.
  const rows: Row[] = [...props.apps, ...unlisted]
    .filter((a) => a.launchable || (a.system && showSystem))
    .filter((a) => !q || a.label.toLowerCase().includes(q) || a.id.toLowerCase().includes(q));
  /** Apps with no friendly name show the last part of the package name; the whole name goes under it. */
  const titleOf = (a: Row) => (a.label === a.id ? a.id.split(".").filter(Boolean).pop() ?? a.id : a.label);
  const levelOf = (id: string): SharedLevel => levelIn(effective, id);
  // Recently installed is every app, newest first; those without a date keep their name order at the end.
  const visible = show === "recent" ? [...rows].sort((a, b) => (b.installedAt ?? -1) - (a.installedAt ?? -1)) : rows.filter((a) => show === "all" || levelOf(a.id) === show);
  const allowedCount = rows.filter((a) => levelOf(a.id) !== "blocked").length;

  function setShared(ids: string[], level: SharedLevel) {
    const next = withSharedLevel(mode, listed, sharedAlwaysOn, ids, level);
    edit(setListed)(next.apps);
    setSharedAlwaysOn(next.alwaysOnApps);
  }
  function setUser(id: string, level: UserLevel) {
    const { [id]: _old, ...rest } = levels;
    void _old;
    edit(setLevels)(level === "default" ? rest : { ...rest, [id]: level });
  }
  /** Sets every app in `ids` to this choice at once (the User's: Default removes the entry). */
  function setUserMany(ids: string[], level: UserLevel) {
    const next = { ...levels };
    for (const id of ids) {
      if (level === "default") delete next[id];
      else next[id] = level;
    }
    edit(setLevels)(next);
  }
  function openBulkTimers() {
    setBulkShared(NO_TIMERS);
    setBulkUser(NO_USER_TIMERS);
    setBulkOpen(true);
  }
  /** Writes the template over the timers of the apps shown. Windows get ids of their own per app, as an app's rules are named after it. */
  function applyBulkTimers() {
    const ids = visible.map((a) => a.id);
    if (isShared) {
      const next = { ...timers };
      for (const id of ids) {
        const t: AppTimers = { ...(bulkShared.limit !== undefined && { limit: bulkShared.limit }), windows: bulkShared.windows.map((w) => ({ ...w, id: newWindowId(id) })) };
        if (t.limit === undefined && t.windows.length === 0) delete next[id];
        else next[id] = t;
      }
      edit(setTimers)(next);
    } else {
      const next = { ...userTimers };
      for (const id of ids) {
        if (bulkUser.limit.kind === "default" && bulkUser.own.length === 0) delete next[id];
        else next[id] = { limit: bulkUser.limit, off: [], own: bulkUser.own.map((w) => ({ ...w, id: newWindowId(id) })) };
      }
      edit(setUserTimers)(next);
    }
    setBulkOpen(false);
    toast(`Timers set for ${ids.length} ${ids.length === 1 ? "app" : "apps"}. Save to keep them.`);
  }
  const defaultTone = (id: string) => (appAccess(sharedNow, id) === "blocked" ? "block" : sharedNow.alwaysOnApps.includes(id) ? "always" : "allow") as "allow" | "block" | "always";
  const defaultLabel = (id: string) => (appAccess(sharedNow, id) === "blocked" ? "Default Block" : sharedNow.alwaysOnApps.includes(id) ? "Default Always" : "Default Allow");

  async function save() {
    if (pinMode === "on" && !validPin(pinDigits)) return setPinTried(true);
    setPinTried(false);
    setState("saving");
    const { version: _v, ...doc } = isShared ? { ...initialShared } : { ...initialUser };
    void _v;
    const body: Record<string, unknown> = isShared
      ? { ...doc, mode, blockedBehaviour, apps: listed, showSystemApps: sharedSystem, alwaysOnApps: sharedAlwaysOn, newApps: draftShared.newApps, restrictions: draftShared.restrictions, timeout: draftShared.timeout, ...timerFields }
      : { ...doc, ...userDoc, newApps: draftUser.newApps, showSystemApps: draftUser.showSystemApps, restrictions: draftUser.restrictions, timeout: draftUser.timeout, ...timerFields };
    for (const k of Object.keys(body)) if (body[k] === undefined) delete body[k];
    const url = isShared ? "/api/admin/policy/shared" : `/api/admin/policy/users/${(props as { userId: string }).userId}`;
    // The policy goes first: its document still holds the old PIN, which the PIN call then replaces.
    const res = policyChanged ? await fetch(url, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }) : { ok: true };
    const pinOk = res.ok && (!pinChanged || (await sendPinChoice(props.pin.scope, pinMode, pinDigits)));
    if (res.ok && pinOk) {
      setState("saved");
      window.dispatchEvent(new Event(POLICY_SAVED));
      toast("Saved. Online devices update within a few seconds; offline ones at their next sync.");
      router.refresh();
    } else {
      setState("error");
    }
  }

  const alwaysDisabled = !supports("always_on_apps");
  const timersDisabled = !supports("rules_engine");
  const greyedInList = [!supports("show_system_apps") && "the System apps switch", !supports("new_apps") && "the New apps choices", alwaysDisabled && "Always", timersDisabled && "timers"].filter(Boolean);
  const volumeDisabled = !supports("volume_caps");
  const dockingDisabled = !supports("docking");
  const sharedResetSaved = initialShared.dailyResetTime ?? "04:00";
  const effectiveTimers = timersFromRules(effective.rules);
  const emptyTimers: AppTimers = { windows: [] };
  const emptyUserTimers: UserAppTimers = { limit: { kind: "default" }, off: [], own: [] };
  // Each timers popup stays a moment after it is closed, to leave in sight.
  const timersShown = useLinger(timersApp);
  const newTimersShown = useLinger(newTimersOpen || null);
  const bulkShown = useLinger(bulkOpen || null);
  const timersLabel = rows.find((r) => r.id === timersShown)?.label ?? timersShown ?? "";
  return (
    <div className="editor">
      <section className="card">
        <h3>{isShared ? "Shared policy" : "Overrides for this User"}</h3>
        {isShared ? (
          <>
            <div className="setting">
              <div><strong>Mode</strong><small>{mode === "whitelist" ? "Only listed apps are allowed." : "Listed apps are blocked."}{why("app_block")}</small></div>
              <Segmented name="mode" label="Mode" value={mode} onChange={edit(setMode)} options={[
                { value: "whitelist", label: "Whitelist", disabled: !supports("app_block") },
                { value: "blacklist", label: "Blacklist", disabled: !supports("app_block") },
              ]} />
            </div>
            <div className="setting">
              <div><strong>Blocked apps are</strong><small>{blockedBehaviour === "hidden" ? "Removed from the home screen." : "Shown greyed out (suspended)."}{!(supports("app_hide") && supports("app_suspend")) && <span className="why">The other choice needs a newer Guard app on your devices.</span>}</small></div>
              <Segmented name="blocked-behaviour" label="Blocked apps are" value={blockedBehaviour} onChange={edit(setBlockedBehaviour)} options={[
                { value: "hidden", label: "Hidden", disabled: !supports("app_hide") },
                { value: "greyed", label: "Greyed out", disabled: !supports("app_suspend") },
              ]} />
            </div>
            <SwitchRow label="Block installs" hint={<>No app can be installed or added, from the Play Store, over ADB or any other route. Allowed while docked in a <DockLink /> with the screen off; the PIN screen on the device can lift it for 5 minutes.{why("block_installs")}</>} checked={sharedInstalls} disabled={!supports("block_installs")} onChange={edit(setSharedInstalls)} />
            <SwitchRow label="Block user switching" hint={<>{USER_SWITCHING_NOTE}{why("block_user_switching")}</>} checked={sharedSwitching} disabled={!supports("block_user_switching")} onChange={edit(setSharedSwitching)} />
            <div className="setting">
              <div><strong>Daily reset</strong><small>When daily limits start counting again. It follows each device's own time zone.{why("rules_engine")}</small></div>
              <input type="time" aria-label="Daily reset time" value={sharedReset} disabled={timersDisabled} onChange={(e) => e.target.value && edit(setSharedReset)(e.target.value)} />
            </div>
            <SharedVolume value={sharedVolume} disabled={volumeDisabled} why={why("volume_caps")} onChange={edit(setSharedVolume)} />
            <SharedDocking value={sharedDocking} disabled={dockingDisabled} why={why("docking")} onChange={edit(setSharedDocking)} />
            <SharedTimeout value={sharedTimeout} disabled={!supports("timeout")} why={why("timeout")} onChange={edit(setSharedTimeout)} />
          </>
        ) : (
          <>
            <p className="muted">
              Shared policy: {draftShared.mode ?? "whitelist"}, blocked apps are {draftShared.blockedBehaviour ?? "hidden"}. Set on the <JumpLink href="/policy">Policy</JumpLink> page. Default below means whatever the shared policy says for that app.
            </p>
            <div className="setting">
              <div><strong>Block installs</strong><small>No app can be installed or added, over ADB included. Allowed while docked in a <DockLink /> with the screen off; the PIN screen can lift it for 5 minutes. Default follows the shared policy.{why("block_installs")}</small></div>
              <Segmented name="user-installs" label="Block installs" value={userInstalls} onChange={edit(setUserInstalls)} options={[
                { value: "inherit", label: `Default ${initialSharedInstalls ? "On" : "Off"}`, disabled: !supports("block_installs") },
                { value: "on", label: "On", disabled: !supports("block_installs") },
                { value: "off", label: "Off", disabled: !supports("block_installs") },
              ]} />
            </div>
            <div className="setting">
              <div><strong>Block user switching</strong><small>{USER_SWITCHING_NOTE} Default follows the shared policy.{why("block_user_switching")}</small></div>
              <Segmented name="user-switching" label="Block user switching" value={userSwitching} onChange={edit(setUserSwitching)} options={[
                { value: "inherit", label: `Default ${initialSharedSwitching ? "On" : "Off"}`, disabled: !supports("block_user_switching") },
                { value: "on", label: "On", disabled: !supports("block_user_switching") },
                { value: "off", label: "Off", disabled: !supports("block_user_switching") },
              ]} />
            </div>
            <div className="setting">
              <div><strong>Daily reset</strong><small>When daily limits start counting again. Default follows the shared policy.{why("rules_engine")}</small></div>
              <Segmented name="user-reset" label="Daily reset" value={userReset === undefined ? "inherit" : "custom"} onChange={(v) => edit(setUserReset)(v === "inherit" ? undefined : (userReset ?? sharedResetSaved))} options={[
                { value: "inherit", label: `Default ${sharedResetSaved}`, disabled: timersDisabled },
                { value: "custom", label: "Custom", disabled: timersDisabled },
              ]} />
            </div>
            {userReset !== undefined && (
              <div className="subsection">
                <div className="setting">
                  <div><strong>Reset time</strong><small>Daily limits start counting again at this time, on each device&apos;s own clock.</small></div>
                  <input type="time" aria-label="Daily reset time" value={userReset} onChange={(e) => e.target.value && edit(setUserReset)(e.target.value)} />
                </div>
              </div>
            )}
            <UserVolumeSetting value={userVolume} shared={volumeFromRules(initialSharedRules)} disabled={volumeDisabled} why={why("volume_caps")} onChange={edit(setUserVolume)} />
            <UserDockingSetting value={userDocking} shared={dockingFromRules(initialSharedRules)} disabled={dockingDisabled} why={why("docking")} onChange={edit(setUserDocking)}>
              {(props as { docking?: DockingSection }).docking && <DockingCard {...(props as { docking: DockingSection }).docking} />}
            </UserDockingSetting>
            <UserTimeout value={userTimeout} shared={initialShared.timeout} disabled={!supports("timeout")} why={why("timeout")} onChange={edit(setUserTimeout)} />
          </>
        )}
        <PinRow isShared={isShared} hint={props.pin.hint} mode={pinMode} digits={pinDigits} invalid={pinTried && !validPin(pinDigits)} onMode={edit(setPinMode)} onDigits={(d) => { edit(setPinDigits)(d); setPinTried(false); }} />
      </section>

      <div className="app-list">
        <div className="list-tools" role="search">
          <div className="list-tools-row">
            <SearchField label="Search apps" placeholder="Search apps" value={query} onChange={setQuery} />
            <Dropdown variant="outlined" label="Show apps" value={show} onChange={setShow} options={[
              { value: "all", label: "All apps" },
              { value: "recent", label: "Recently installed" },
              { value: "blocked", label: "Blocked" },
              { value: "allowed", label: "Allowed" },
              { value: "always", label: "Always" },
            ]} />
          </div>
          <div className="list-tools-meta">
            <label className="inline-switch"><input type="checkbox" role="switch" className="sm" checked={showSystem} disabled={!supports("show_system_apps")} onChange={(e) => setShowSystem(e.target.checked)} />System apps</label>
            <label className="inline-switch"><input type="checkbox" role="switch" className="sm" checked={showPackages} onChange={(e) => changeShowPackages(e.target.checked)} />Package names</label>
            {props.apps.length > 0 && <span className="summary">{visible.length} {visible.length === 1 ? "app" : "apps"} shown · {allowedCount} of {rows.length} allowed</span>}
          </div>
        </div>
        {greyedInList.length > 0 && props.apps.length > 0 && <p className="list-note why">{greyedInList.join(", ").replace(/^./, (c) => c.toUpperCase())}: {noneCan.replace(/^./, (c) => c.toLowerCase())}</p>}
        {props.apps.length === 0 && <EmptyState icon="apps" title="No apps yet">They appear here after a paired device syncs.</EmptyState>}
        {show === "recent" && props.apps.length > 0 && !rows.some((a) => a.installedAt !== undefined) && <p className="summary list-note">No install dates yet. A device sends them once its Guard app is up to date.</p>}

        {props.apps.length > 0 && (
          <>
          <DataTable className="app-table" storageKey="ruthless.appColumns" columns={APP_COLUMNS(isShared)} fit={[{ column: 1, selector: ".c-choice .segmented" }]}>
              <tbody>
                <tr className="bulk-row new-apps-row">
                  <td className="c-app">
                    <div className="app">
                      <span className="app-icon bulk-icon" style={{ "--shape": NEW_SHAPE.polygon, "--tilt": `${NEW_SHAPE.tilt}deg` } as CSSProperties}><Icon name="plus" /></span>
                      <span>
                        <strong>New apps</strong>
                        <small className="muted">What an app gets when it first turns up. System apps with no icon start as Always.</small>
                      </span>
                    </div>
                  </td>
                  <td className="c-choice">
{isShared ? (
                      <Segmented compact name="level-new" label="Access for new apps" value={effective.newApps.access} onChange={edit(setNewAccess)} options={[
                        { value: "blocked", tone: "block", label: "Block", disabled: !supports("new_apps") },
                        { value: "allowed", tone: "allow", label: "Allow", disabled: !supports("new_apps") },
                        { value: "always", tone: "always", label: "Always", disabled: !supports("new_apps") || alwaysDisabled },
                      ]} />
                    ) : (
                      <Segmented compact name="level-new" label="Access for new apps for this User" value={userNewLevel} onChange={edit(setUserNewLevel)} options={[
                        { value: "default", label: `Default ${sharedNow.newApps.access === "blocked" ? "Block" : sharedNow.newApps.access === "allowed" ? "Allow" : "Always"}`, tone: sharedNow.newApps.access === "blocked" ? "block" : sharedNow.newApps.access === "allowed" ? "allow" : "always", disabled: !supports("new_apps") },
                        { value: "allow", tone: "allow", label: "Allow", disabled: !supports("new_apps") },
                        { value: "block", tone: "block", label: "Block", disabled: !supports("new_apps") },
                        { value: "always", tone: "always", label: "Always", disabled: !supports("new_apps") || alwaysDisabled },
                      ]} />
                    )}
                  </td>
                  <td className="c-timers">
                    <button type="button" className="secondary" aria-label="Timers for new apps" onClick={() => setNewTimersOpen(true)}>{summaryOf(timersFromNew(effective.newApps.timer))}</button>
                  </td>
                </tr>
                {visible.length > 0 && (
                  <tr className="bulk-row">
                    <td className="c-app">
                      <div className="app">
                        <span className="app-icon bulk-icon" style={{ "--shape": BULK_SHAPE.polygon, "--tilt": `${BULK_SHAPE.tilt}deg` } as CSSProperties}><Icon name="settings" /></span>
                        <span>
                          <strong>All shown apps</strong>
                          <small className="muted">{visible.length} {visible.length === 1 ? "app" : "apps"}. Search and the filter narrow it.</small>
                        </span>
                      </div>
                    </td>
                    <td className="c-choice">
                      {isShared ? (
                        <Segmented compact name="level-bulk" label="Access for all shown apps" value={commonLevel(visible.map((a) => sharedLevelOf(mode, listed, sharedAlwaysOn, a.id)))} onChange={(level) => level !== "mixed" && setShared(visible.map((a) => a.id), level)} options={[
                          { value: "blocked", tone: "block", label: "Block" },
                          { value: "allowed", tone: "allow", label: "Allow" },
                          { value: "always", tone: "always", label: "Always", disabled: alwaysDisabled },
                        ]} />
                      ) : (
                        <Segmented compact name="level-bulk" label="Access for all shown apps" value={commonLevel(visible.map((a) => levels[a.id] ?? "default"))} onChange={(level) => level !== "mixed" && setUserMany(visible.map((a) => a.id), level)} options={[
                          { value: "default", label: "Default" },
                          { value: "allow", tone: "allow", label: "Allow" },
                          { value: "block", tone: "block", label: "Block" },
                          { value: "always", tone: "always", label: "Always", disabled: alwaysDisabled },
                        ]} />
                      )}
                    </td>
                    <td className="c-timers">
                      <button type="button" className="secondary" disabled={timersDisabled} aria-label="Set timers for all shown apps" onClick={openBulkTimers}>Set timers</button>
                    </td>
                  </tr>
                )}
                {visible.map((a) => (
                  <tr key={a.id}>
                    <td className="c-app">
                      <div className="app">
                        <AppIcon id={a.id} label={titleOf(a)} />
                        <span>
                          <strong>{titleOf(a)}</strong>
                          {show === "recent" && a.installedAt !== undefined && <small className="muted">Installed {installDay(a.installedAt)}</small>}
                          <small className="muted">
                            {(showPackages || a.label === a.id) && a.id}
                            {a.unknown && " (not reported by any device)"}
                            {!a.launchable && " system"}
                          </small>
                        </span>
                      </div>
                    </td>
                    <td className="c-choice">
                      {isShared ? (
                        <Segmented compact name={`level-${a.id}`} label={`Access: ${a.label}`} value={sharedLevelOf(mode, listed, sharedAlwaysOn, a.id)} onChange={(level) => setShared([a.id], level)} options={[
                          { value: "blocked", tone: "block", label: "Block" },
                          { value: "allowed", tone: "allow", label: "Allow" },
                          { value: "always", tone: "always", label: "Always", disabled: alwaysDisabled },
                        ]} />
                      ) : (
                        <Segmented compact name={`level-${a.id}`} label={`Access for this User: ${a.label}`} value={levels[a.id] ?? "default"} onChange={(level) => setUser(a.id, level)} options={[
                          { value: "default", label: defaultLabel(a.id), tone: defaultTone(a.id) },
                          { value: "allow", tone: "allow", label: "Allow" },
                          { value: "block", tone: "block", label: "Block" },
                          { value: "always", tone: "always", label: "Always", disabled: alwaysDisabled },
                        ]} />
                      )}
                    </td>
                    <td className="c-timers">
                      <button type="button" className="secondary" aria-label={`Timers for ${a.label}`} onClick={() => setTimersApp(a.id)}>{summaryOf(effectiveTimers[a.id])}</button>
                    </td>
                  </tr>
                ))}
              </tbody>
          </DataTable>
          {visible.length === 0 && <EmptyState icon="search" title="No apps match">Clear the search or switch the filter back to All.</EmptyState>}
          <p className="summary list-note">
            Always means allowed, and the app keeps working when a daily limit or a schedule would block it, or a docking penalty applies. A blocked app stays blocked.
          </p>
        </>
      )}
      </div>

      {timersShown !== null && (isShared ? (
        <AppTimersDialog scope="shared" open={timersApp !== null} app={timersShown} label={timersLabel} disabled={timersDisabled} why={why("rules_engine")} noUsage={props.noUsage} onClose={() => setTimersApp(null)}
          value={timers[timersShown] ?? emptyTimers} onChange={(v) => edit(setTimers)({ ...timers, [timersShown]: v })} />
      ) : (
        <AppTimersDialog scope="user" open={timersApp !== null} app={timersShown} label={timersLabel} disabled={timersDisabled} why={why("rules_engine")} noUsage={props.noUsage} onClose={() => setTimersApp(null)}
          value={userTimers[timersShown] ?? emptyUserTimers} shared={timersFromRules(initialSharedRules)[timersShown] ?? emptyTimers} onChange={(v) => edit(setUserTimers)({ ...userTimers, [timersShown]: v })} />
      ))}
      {newTimersShown && (isShared ? (
        <AppTimersDialog scope="shared" open={newTimersOpen} app="new" label="Timers for new apps" disabled={timersDisabled} why={why("rules_engine")} noUsage={props.noUsage} onClose={() => setNewTimersOpen(false)}
          value={newTimers} onChange={edit(setNewTimers)} />
      ) : (
        <AppTimersDialog scope="shared" open={newTimersOpen} app="new" label="Timers for new apps" disabled={timersDisabled || userNewTimers === undefined} why={why("rules_engine")} noUsage={props.noUsage} onClose={() => setNewTimersOpen(false)}
          header={
            <div className="setting">
              <div><strong>Limits for new apps</strong><small>Custom replaces the shared limit and windows as a whole.{userNewTimers === undefined && <span className="why">On Default they are the shared ones: choose Custom to change them.</span>}</small></div>
              <Segmented compact name="user-new-timers" label="Limits for new apps" value={userNewTimers === undefined ? "default" : "custom"} onChange={(v) => edit(setUserNewTimers)(v === "default" ? undefined : timersFromNew(sharedNow.newApps.timer))} options={[
                { value: "default", label: "Default", disabled: timersDisabled },
                { value: "custom", label: "Custom", disabled: timersDisabled },
              ]} />
            </div>
          }
          value={userNewTimers ?? timersFromNew(sharedNow.newApps.timer)} onChange={(v) => edit(setUserNewTimers)(v)} />
      ))}
      {bulkShown && (isShared ? (
        <AppTimersDialog scope="shared" open={bulkOpen} app="bulk" label="Timers for all shown apps" disabled={timersDisabled} why={why("rules_engine")} noUsage={props.noUsage} onClose={() => setBulkOpen(false)}
          value={bulkShared} onChange={setBulkShared} bulk={{ count: visible.length, onApply: applyBulkTimers }} />
      ) : (
        <AppTimersDialog scope="user" open={bulkOpen} app="bulk" label="Timers for all shown apps" disabled={timersDisabled} why={why("rules_engine")} noUsage={props.noUsage} onClose={() => setBulkOpen(false)}
          value={bulkUser} shared={NO_TIMERS} onChange={setBulkUser} bulk={{ count: visible.length, onApply: applyBulkTimers }} />
      ))}
      {leaveDialog}
      <SaveBar visible={dirty || state === "saving" || state === "error"} status={state === "error" ? "error" : state === "saving" ? "saving" : "dirty"} onDiscard={discard} onSave={save} />
    </div>
  );
}
