"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { AppIcon } from "@/app/app-icon";
import { SaveBar, Segmented, SwitchRow } from "@/app/controls";
import { Icon } from "@/app/icons";
import { PinRow } from "./pin-row";
import { useToast } from "@/app/toast";
import type { InstalledApp } from "@/lib/apps";
import { savePrefs } from "@/lib/prefs";
import { appAccess, mergePolicy, type SharedPolicy, type UserPolicy } from "@/lib/merge";
import { POLICY_SAVED, quickGrantsOf, rulesFromTimers, timersFromRules, userRulesFromTimers, userTimersFromRules, withQuickGrants, type AppTimers, type UserAppTimers } from "@/lib/timer-rules";
import { rulesWithVolume, userRulesWithVolume, userVolumeFromRules, volumeFromRules, type UserVolume, type VolumeCap } from "@/lib/volume-rules";
import { dockingFromRules, rulesWithDocking, userDockingFromRules, userRulesWithDocking, type DockingConfig, type UserDocking } from "@/lib/docking-rules";
import { AppTimersDialog, summaryOf } from "./app-timers-dialog";
import { SharedDocking, UserDockingSetting } from "./docking-settings";
import { SharedVolume, UserVolumeSetting } from "./volume-settings";
import { sharedLevelOf, userDocFrom, userLevelsFrom, withSharedLevel, type SharedLevel, type UserLevel } from "@/lib/policy-levels";

type Props =
  | { scope: "shared"; initial: SharedPolicy; apps: InstalledApp[]; features: string[]; showPackages: boolean; pin: PinProps }
  | { scope: "user"; userId: string; initial: UserPolicy; shared: SharedPolicy; apps: InstalledApp[]; features: string[]; showPackages: boolean; pin: PinProps };

type PinProps = { scope: string; label: string; value?: string; hint: string; inherited?: boolean };
type Row = InstalledApp & { unknown?: boolean };
type Tri = "inherit" | "on" | "off";
type Show = "all" | "blocked" | "allowed" | "always";
type Restrictions = NonNullable<SharedPolicy["restrictions"]>;

/** `restrictions` with `blockInstalls` set, or removed when [value] is undefined. The other keys are kept as they are. */
function withBlockInstalls(restrictions: Restrictions | undefined, value: boolean | undefined): Restrictions | undefined {
  const { blockInstalls: _old, ...rest } = restrictions ?? {};
  void _old;
  const next = value === undefined ? rest : { ...rest, blockInstalls: value };
  return Object.keys(next).length ? next : undefined;
}

const orUndefined = <T,>(list: T[]) => (list.length ? list : undefined);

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
  const [sharedSystem, setSharedSystem] = useState(initialShared.showSystemApps ?? false);
  const [sharedAlwaysOn, setSharedAlwaysOn] = useState(sharedAlways);
  // User fields: one choice per app, and Default (no entry) follows the shared policy.
  const initialLevels = userLevelsFrom(initialUser, sharedAlways);
  const [levels, setLevels] = useState(initialLevels);
  const initialSystem: Tri = initialUser.showSystemApps === undefined ? "inherit" : initialUser.showSystemApps ? "on" : "off";
  const [userSystem, setUserSystem] = useState(initialSystem);
  // Block installs is on unless a policy says otherwise.
  const initialSharedInstalls = initialShared.restrictions?.blockInstalls ?? true;
  const [sharedInstalls, setSharedInstalls] = useState(initialSharedInstalls);
  const initialUserInstalls: Tri = initialUser.restrictions?.blockInstalls === undefined ? "inherit" : initialUser.restrictions.blockInstalls ? "on" : "off";
  const [userInstalls, setUserInstalls] = useState(initialUserInstalls);

  // Timers: limits and windows live in `rules`, the quick grant buttons in `appSettings`, the reset time on its own.
  const initialSharedRules = initialShared.rules ?? [];
  const initialUserRules = initialUser.rules ?? [];
  const [timers, setTimers] = useState(() => timersFromRules(initialSharedRules));
  const [userTimers, setUserTimers] = useState(() => userTimersFromRules(initialUserRules, initialSharedRules));
  const [sharedQuick, setSharedQuick] = useState(() => quickGrantsOf(initialShared.appSettings));
  const [userQuick, setUserQuick] = useState(() => quickGrantsOf(initialUser.appSettings));
  const [sharedReset, setSharedReset] = useState(initialShared.dailyResetTime ?? "04:00");
  const [userReset, setUserReset] = useState<string | undefined>(initialUser.dailyResetTime);
  const [timersApp, setTimersApp] = useState<string | null>(null);
  // The volume cap is one `volume_cap` rule, kept next to the timers in `rules`.
  const [sharedVolume, setSharedVolume] = useState<VolumeCap | undefined>(() => volumeFromRules(initialSharedRules));
  const [userVolume, setUserVolume] = useState<UserVolume>(() => userVolumeFromRules(initialUserRules, initialSharedRules));
  // The docking rule is one `docking` rule, kept in `rules` as well.
  const [sharedDocking, setSharedDocking] = useState<DockingConfig | undefined>(() => dockingFromRules(initialSharedRules));
  const [userDocking, setUserDocking] = useState<UserDocking>(() => userDockingFromRules(initialUserRules, initialSharedRules));
  // The Play Store is hidden unless this is on, or the tablet is docked with the screen off.
  const [sharedPlayStore, setSharedPlayStore] = useState(initialShared.playStoreEnabled ?? false);
  const initialPlayStore: Tri = initialUser.playStoreEnabled === undefined ? "inherit" : initialUser.playStoreEnabled ? "on" : "off";
  const [userPlayStore, setUserPlayStore] = useState(initialPlayStore);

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
  const unsupported = (cap: string) => (supports(cap) ? undefined : "No device of this User reports this capability.");

  const sharedRules = rulesWithDocking(rulesWithVolume(rulesFromTimers(timers, initialSharedRules), sharedVolume), sharedDocking);
  const timerFields = isShared
    ? { rules: orUndefined(sharedRules), appSettings: withQuickGrants(initialShared.appSettings, sharedQuick), dailyResetTime: sharedReset === (initialShared.dailyResetTime ?? "04:00") ? initialShared.dailyResetTime : sharedReset }
    : { rules: orUndefined(userRulesWithDocking(userRulesWithVolume(userRulesFromTimers(userTimers, initialUserRules, initialSharedRules), userVolume, initialSharedRules), userDocking, initialSharedRules)), appSettings: withQuickGrants(initialUser.appSettings, userQuick), dailyResetTime: userReset };
  const draftShared: SharedPolicy = {
    ...initialShared, mode, blockedBehaviour, apps: listed, showSystemApps: sharedSystem, alwaysOnApps: sharedAlwaysOn, playStoreEnabled: sharedPlayStore,
    restrictions: withBlockInstalls(initialShared.restrictions, sharedInstalls),
    ...(isShared ? timerFields : {}),
  };
  const userDoc = userDocFrom(levels, sharedAlways);
  const draftUser: UserPolicy = {
    ...initialUser, ...userDoc, showSystemApps: userSystem === "inherit" ? undefined : userSystem === "on", playStoreEnabled: userPlayStore === "inherit" ? undefined : userPlayStore === "on",
    restrictions: withBlockInstalls(initialUser.restrictions, userInstalls === "inherit" ? undefined : userInstalls === "on"),
    ...(isShared ? {} : timerFields),
  };
  const effective = mergePolicy(draftShared, isShared ? { version: 0 } : draftUser);
  // What a User gets from Default: the shared policy as it is saved.
  const sharedNow = mergePolicy(initialShared, { version: 0 });

  // Unsaved means the draft differs from what is saved, so putting a change back removes the save bar.
  const sameSet = (a: string[], b: string[]) => a.length === b.length && a.every((id) => b.includes(id));
  const savedUserDoc = userDocFrom(initialLevels, sharedAlways);
  // The saved timers go through the same conversion as the draft, so only a real difference counts.
  const savedTimerFields = isShared
    ? { rules: orUndefined(rulesWithDocking(rulesWithVolume(rulesFromTimers(timersFromRules(initialSharedRules), initialSharedRules), volumeFromRules(initialSharedRules)), dockingFromRules(initialSharedRules))), appSettings: withQuickGrants(initialShared.appSettings, quickGrantsOf(initialShared.appSettings)), dailyResetTime: initialShared.dailyResetTime }
    : { rules: orUndefined(userRulesWithDocking(userRulesWithVolume(userRulesFromTimers(userTimersFromRules(initialUserRules, initialSharedRules), initialUserRules, initialSharedRules), userVolumeFromRules(initialUserRules, initialSharedRules), initialSharedRules), userDockingFromRules(initialUserRules, initialSharedRules), initialSharedRules)), appSettings: withQuickGrants(initialUser.appSettings, quickGrantsOf(initialUser.appSettings)), dailyResetTime: initialUser.dailyResetTime };
  const timersChanged = JSON.stringify(timerFields) !== JSON.stringify(savedTimerFields);
  const changed = timersChanged || (isShared
    ? mode !== (initialShared.mode ?? "whitelist") || blockedBehaviour !== (initialShared.blockedBehaviour ?? "hidden") || sharedSystem !== (initialShared.showSystemApps ?? false) || sharedInstalls !== initialSharedInstalls || sharedPlayStore !== (initialShared.playStoreEnabled ?? false)
      || !sameSet(listed, initialShared.apps ?? []) || !sameSet(sharedAlwaysOn, sharedAlways)
    : JSON.stringify(userDoc) !== JSON.stringify(savedUserDoc) || userSystem !== initialSystem || userInstalls !== initialUserInstalls || userPlayStore !== initialPlayStore);
  const dirty = changed && state !== "saved";

  useEffect(() => {
    if (!dirty) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);

  function discard() {
    setMode(initialShared.mode ?? "whitelist");
    setBlockedBehaviour(initialShared.blockedBehaviour ?? "hidden");
    setListed(initialShared.apps ?? []);
    setSharedSystem(initialShared.showSystemApps ?? false);
    setSharedAlwaysOn(sharedAlways);
    setLevels(initialLevels);
    setUserSystem(initialSystem);
    setSharedInstalls(initialSharedInstalls);
    setUserInstalls(initialUserInstalls);
    setTimers(timersFromRules(initialSharedRules));
    setUserTimers(userTimersFromRules(initialUserRules, initialSharedRules));
    setSharedVolume(volumeFromRules(initialSharedRules));
    setUserVolume(userVolumeFromRules(initialUserRules, initialSharedRules));
    setSharedDocking(dockingFromRules(initialSharedRules));
    setUserDocking(userDockingFromRules(initialUserRules, initialSharedRules));
    setSharedPlayStore(initialShared.playStoreEnabled ?? false);
    setUserPlayStore(initialPlayStore);
    setSharedQuick(quickGrantsOf(initialShared.appSettings));
    setUserQuick(quickGrantsOf(initialUser.appSettings));
    setSharedReset(initialShared.dailyResetTime ?? "04:00");
    setUserReset(initialUser.dailyResetTime);
    setState("idle");
  }

  const known = new Set(props.apps.map((a) => a.id));
  const unknown = [...new Set([...listed, ...sharedAlwaysOn, ...Object.keys(levels), ...sharedAlways])].filter((id) => !known.has(id));
  const q = query.trim().toLowerCase();
  // Apps named in the policy but never reported stay visible, so they can be removed.
  const rows: Row[] = [...props.apps, ...unknown.map((id): Row => ({ id, label: id, launchable: true, system: false, unknown: true }))]
    .filter((a) => a.launchable || (a.system && effective.showSystemApps))
    .filter((a) => !q || a.label.toLowerCase().includes(q) || a.id.toLowerCase().includes(q));
  const levelOf = (id: string): SharedLevel => (appAccess(effective, id) === "blocked" ? "blocked" : effective.alwaysOnApps.includes(id) ? "always" : "allowed");
  const visible = rows.filter((a) => show === "all" || levelOf(a.id) === show);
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
  const defaultLabel = (id: string) => (appAccess(sharedNow, id) === "blocked" ? "Default Block" : sharedNow.alwaysOnApps.includes(id) ? "Default Always" : "Default Allow");

  async function save() {
    setState("saving");
    const { version: _v, ...doc } = isShared ? { ...initialShared } : { ...initialUser };
    void _v;
    const body: Record<string, unknown> = isShared
      ? { ...doc, mode, blockedBehaviour, apps: listed, showSystemApps: sharedSystem, alwaysOnApps: sharedAlwaysOn, playStoreEnabled: sharedPlayStore, restrictions: draftShared.restrictions, ...timerFields }
      : { ...doc, ...userDoc, showSystemApps: draftUser.showSystemApps, playStoreEnabled: draftUser.playStoreEnabled, restrictions: draftUser.restrictions, ...timerFields };
    for (const k of Object.keys(body)) if (body[k] === undefined) delete body[k];
    const url = isShared ? "/api/admin/policy/shared" : `/api/admin/policy/users/${(props as { userId: string }).userId}`;
    const res = await fetch(url, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    if (res.ok) {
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
  const volumeDisabled = !supports("volume_caps");
  const dockingDisabled = !supports("docking");
  const sharedResetSaved = initialShared.dailyResetTime ?? "04:00";
  const effectiveTimers = timersFromRules(effective.rules);
  const emptyTimers: AppTimers = { windows: [] };
  const emptyUserTimers: UserAppTimers = { limit: { kind: "default" }, off: [], own: [] };
  const timersLabel = rows.find((r) => r.id === timersApp)?.label ?? timersApp ?? "";
  return (
    <div className="editor">
      <section className="card">
        <h3>{isShared ? "Shared policy" : "Overrides for this User"}</h3>
        {isShared ? (
          <>
            <div className="setting">
              <div><strong>Mode</strong><small>{mode === "whitelist" ? "Only listed apps are allowed." : "Listed apps are blocked."}</small></div>
              <Segmented name="mode" label="Mode" value={mode} onChange={edit(setMode)} options={[
                { value: "whitelist", label: "Whitelist", disabled: !supports("app_block") },
                { value: "blacklist", label: "Blacklist", disabled: !supports("app_block") },
              ]} />
            </div>
            <div className="setting">
              <div><strong>Blocked apps are</strong><small>{blockedBehaviour === "hidden" ? "Removed from the home screen." : "Shown greyed out (suspended)."}</small></div>
              <Segmented name="blocked-behaviour" label="Blocked apps are" value={blockedBehaviour} onChange={edit(setBlockedBehaviour)} options={[
                { value: "hidden", label: "Hidden", disabled: !supports("app_hide") },
                { value: "greyed", label: "Greyed out", disabled: !supports("app_suspend") },
              ]} />
            </div>
            <SwitchRow label="Show system apps" hint="List them too, so they can be blocked on purpose." title={unsupported("show_system_apps")} checked={sharedSystem} disabled={!supports("show_system_apps")} onChange={edit(setSharedSystem)} />
            <SwitchRow label="Block installs" hint="No app can be installed or added, from the Play Store or any other source. Allowed while docked with the screen off, and over ADB." title={unsupported("block_installs")} checked={sharedInstalls} disabled={!supports("block_installs")} onChange={edit(setSharedInstalls)} />
            <div className="setting" title={unsupported("rules_engine")}>
              <div><strong>Daily reset</strong><small>When daily limits start counting again. It follows each device's own time zone.</small></div>
              <input type="time" aria-label="Daily reset time" value={sharedReset} disabled={timersDisabled} onChange={(e) => e.target.value && edit(setSharedReset)(e.target.value)} />
            </div>
            <SharedVolume value={sharedVolume} disabled={volumeDisabled} title={unsupported("volume_caps")} onChange={edit(setSharedVolume)} />
            <SwitchRow label="Enable Play Store" hint="Off: the Play Store is hidden, and only shows while the tablet is docked with the screen off, so apps update overnight but nobody can open it. On: it is always there." title={unsupported("play_store_toggle")} checked={sharedPlayStore} disabled={!supports("play_store_toggle")} onChange={edit(setSharedPlayStore)} />
            <SharedDocking value={sharedDocking} disabled={dockingDisabled} title={unsupported("docking")} onChange={edit(setSharedDocking)} />
          </>
        ) : (
          <>
            <p className="muted">
              Shared policy: {draftShared.mode ?? "whitelist"}, blocked apps are {draftShared.blockedBehaviour ?? "hidden"}. Set on the <Link href="/policy">Policy</Link> page. Default below means whatever the shared policy says for that app.
            </p>
            <div className="setting" title={unsupported("show_system_apps")}>
              <div><strong>Show system apps</strong><small>List them too, so they can be blocked on purpose. Default follows the shared policy.</small></div>
              <Segmented name="user-system" label="Show system apps" value={userSystem} onChange={edit(setUserSystem)} options={[
                { value: "inherit", label: `Default ${initialShared.showSystemApps ? "On" : "Off"}`, disabled: !supports("show_system_apps") },
                { value: "on", label: "On", disabled: !supports("show_system_apps") },
                { value: "off", label: "Off", disabled: !supports("show_system_apps") },
              ]} />
            </div>
            <div className="setting" title={unsupported("block_installs")}>
              <div><strong>Block installs</strong><small>No app can be installed or added, except while docked with the screen off, and over ADB. Default follows the shared policy.</small></div>
              <Segmented name="user-installs" label="Block installs" value={userInstalls} onChange={edit(setUserInstalls)} options={[
                { value: "inherit", label: `Default ${initialSharedInstalls ? "On" : "Off"}`, disabled: !supports("block_installs") },
                { value: "on", label: "On", disabled: !supports("block_installs") },
                { value: "off", label: "Off", disabled: !supports("block_installs") },
              ]} />
            </div>
            <div className="setting" title={unsupported("rules_engine")}>
              <div><strong>Daily reset</strong><small>When daily limits start counting again. Default follows the shared policy.</small></div>
              <div className="inline-fields">
                <Segmented name="user-reset" label="Daily reset" value={userReset === undefined ? "inherit" : "custom"} onChange={(v) => edit(setUserReset)(v === "inherit" ? undefined : (userReset ?? sharedResetSaved))} options={[
                  { value: "inherit", label: `Default ${sharedResetSaved}`, disabled: timersDisabled },
                  { value: "custom", label: "Custom", disabled: timersDisabled },
                ]} />
                {userReset !== undefined && <input type="time" aria-label="Daily reset time" value={userReset} onChange={(e) => e.target.value && edit(setUserReset)(e.target.value)} />}
              </div>
            </div>
            <UserVolumeSetting value={userVolume} shared={volumeFromRules(initialSharedRules)} disabled={volumeDisabled} title={unsupported("volume_caps")} onChange={edit(setUserVolume)} />
            <div className="setting" title={unsupported("play_store_toggle")}>
              <div><strong>Enable Play Store</strong><small>Off: hidden, except while docked with the screen off. On: always there. Default follows the shared policy.</small></div>
              <Segmented name="user-play-store" label="Enable Play Store" value={userPlayStore} onChange={edit(setUserPlayStore)} options={[
                { value: "inherit", label: `Default ${initialShared.playStoreEnabled ? "On" : "Off"}`, disabled: !supports("play_store_toggle") },
                { value: "on", label: "On", disabled: !supports("play_store_toggle") },
                { value: "off", label: "Off", disabled: !supports("play_store_toggle") },
              ]} />
            </div>
            <UserDockingSetting value={userDocking} shared={dockingFromRules(initialSharedRules)} disabled={dockingDisabled} title={unsupported("docking")} onChange={edit(setUserDocking)} />
          </>
        )}
        <PinRow scope={props.pin.scope} label={props.pin.label} pin={props.pin.value} hint={props.pin.hint} inherited={props.pin.inherited} />
      </section>

      <div className="tools">
        <label className="search"><Icon name="search" /><input type="search" placeholder="Search apps" aria-label="Search apps" value={query} onChange={(e) => setQuery(e.target.value)} /></label>
        <Segmented compact name="show" label="Show apps" value={show} onChange={setShow} options={[
          { value: "all", label: "All" },
          { value: "blocked", label: "Blocked" },
          { value: "allowed", label: "Allowed" },
          { value: "always", label: "Always" },
        ]} />
        <label className="inline-switch"><input type="checkbox" role="switch" className="sm" checked={showPackages} onChange={(e) => changeShowPackages(e.target.checked)} />Package names</label>
        {isShared && (
          <>
            <button type="button" className="secondary" onClick={() => setShared(visible.map((r) => r.id), "blocked")}>Block shown</button>
            <button type="button" className="secondary" onClick={() => setShared(visible.filter((r) => levelOf(r.id) === "blocked").map((r) => r.id), "allowed")}>Allow shown</button>
          </>
        )}
      </div>
      <p className="summary">
        Always means allowed, and the app keeps working when a daily limit or a schedule would block it, or a docking penalty applies. A blocked app stays blocked.
      </p>
      {props.apps.length === 0 && <div className="empty"><strong>No apps yet</strong><span>They appear here after a paired device syncs.</span></div>}

      {props.apps.length > 0 && (
        <>
          <p className="summary">{visible.length} {visible.length === 1 ? "app" : "apps"} shown · {allowedCount} of {rows.length} allowed</p>
          <div className="table-wrap">
            <table className="app-table">
              <thead>
                <tr>
                  <th>App</th>
                  <th>{isShared ? "Access" : "Access for this User"}</th>
                  <th>Timers</th>
                </tr>
              </thead>
              <tbody>
                {visible.map((a) => (
                  <tr key={a.id}>
                    <td className="c-app">
                      <div className="app">
                        <AppIcon id={a.id} label={a.label} />
                        <span>
                          <strong>{a.label}</strong>
                          <small className="muted">
                            {showPackages && a.label !== a.id && a.id}
                            {a.unknown && " (not reported by any device)"}
                            {!a.launchable && " system"}
                          </small>
                        </span>
                      </div>
                    </td>
                    <td className="c-choice">
                      {isShared ? (
                        <Segmented compact name={`level-${a.id}`} label={`Access: ${a.label}`} value={sharedLevelOf(mode, listed, sharedAlwaysOn, a.id)} onChange={(level) => setShared([a.id], level)} options={[
                          { value: "blocked", label: "Blocked" },
                          { value: "allowed", label: "Allowed" },
                          { value: "always", label: "Always", disabled: alwaysDisabled },
                        ]} />
                      ) : (
                        <Segmented compact name={`level-${a.id}`} label={`Access for this User: ${a.label}`} value={levels[a.id] ?? "default"} onChange={(level) => setUser(a.id, level)} options={[
                          { value: "default", label: defaultLabel(a.id) },
                          { value: "allow", label: "Allow" },
                          { value: "block", label: "Block" },
                          { value: "always", label: "Always", disabled: alwaysDisabled },
                        ]} />
                      )}
                    </td>
                    <td className="c-timers">
                      <button type="button" className="secondary" title={unsupported("rules_engine")} aria-label={`Timers for ${a.label}`} onClick={() => setTimersApp(a.id)}>{summaryOf(effectiveTimers[a.id])}</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {visible.length === 0 && <div className="empty"><strong>No apps match</strong><span>Clear the search or switch the filter back to All.</span></div>}
        </>
      )}

      {timersApp !== null && (isShared ? (
        <AppTimersDialog scope="shared" open app={timersApp} label={timersLabel} disabled={timersDisabled} onClose={() => setTimersApp(null)}
          value={timers[timersApp] ?? emptyTimers} onChange={(v) => edit(setTimers)({ ...timers, [timersApp]: v })}
          quick={sharedQuick[timersApp] ?? []} onQuick={(v) => edit(setSharedQuick)({ ...sharedQuick, [timersApp]: v })} />
      ) : (
        <AppTimersDialog scope="user" open app={timersApp} label={timersLabel} disabled={timersDisabled} onClose={() => setTimersApp(null)}
          value={userTimers[timersApp] ?? emptyUserTimers} shared={timersFromRules(initialSharedRules)[timersApp] ?? emptyTimers} onChange={(v) => edit(setUserTimers)({ ...userTimers, [timersApp]: v })}
          quick={userQuick[timersApp] ?? []} sharedQuick={quickGrantsOf(initialShared.appSettings)[timersApp] ?? []} onQuick={(v) => edit(setUserQuick)({ ...userQuick, [timersApp]: v })} />
      ))}
      <SaveBar visible={dirty || state === "saving" || state === "error"} status={state === "error" ? "error" : state === "saving" ? "saving" : "dirty"} onDiscard={discard} onSave={save} />
    </div>
  );
}
