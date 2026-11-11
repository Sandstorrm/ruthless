"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import type { InstalledApp } from "@/lib/apps";
import { appAccess, mergePolicy, type SharedPolicy, type UserPolicy } from "@/lib/merge";

type Props =
  | { scope: "shared"; initial: SharedPolicy; apps: InstalledApp[]; features: string[] }
  | { scope: "user"; userId: string; initial: UserPolicy; shared: SharedPolicy; apps: InstalledApp[]; features: string[] };

type Row = InstalledApp & { unknown?: boolean };
type Tri = "inherit" | "on" | "off";
type Choice = "inherit" | "allow" | "block";

const without = (list: string[], id: string) => list.filter((x) => x !== id);
const withId = (list: string[], id: string) => (list.includes(id) ? list : [...list, id]);
const toggle = (list: string[], id: string, on: boolean) => (on ? withId(list, id) : without(list, id));

export function PolicyEditor(props: Props) {
  const router = useRouter();
  const isShared = props.scope === "shared";
  const initialShared = (isShared ? props.initial : (props as { shared: SharedPolicy }).shared) as SharedPolicy;
  const initialUser = (isShared ? { version: 0 } : props.initial) as UserPolicy;

  // Shared fields.
  const [mode, setMode] = useState(initialShared.mode ?? "whitelist");
  const [blockedBehaviour, setBlockedBehaviour] = useState(initialShared.blockedBehaviour ?? "hidden");
  const [listed, setListed] = useState(initialShared.apps ?? []);
  const [sharedSystem, setSharedSystem] = useState(initialShared.showSystemApps ?? false);
  const [sharedAlwaysOn, setSharedAlwaysOn] = useState(initialShared.alwaysOnApps ?? []);
  // User fields.
  const [whitelist, setWhitelist] = useState(initialUser.whitelist ?? []);
  const [blacklist, setBlacklist] = useState(initialUser.blacklist ?? []);
  const [userSystem, setUserSystem] = useState<Tri>(initialUser.showSystemApps === undefined ? "inherit" : initialUser.showSystemApps ? "on" : "off");
  const [ownAlwaysOn, setOwnAlwaysOn] = useState(initialUser.alwaysOnApps !== undefined);
  const [userAlwaysOn, setUserAlwaysOn] = useState(initialUser.alwaysOnApps ?? initialShared.alwaysOnApps ?? []);

  const [query, setQuery] = useState("");
  const [state, setState] = useState<"idle" | "saving" | "saved" | "error">("idle");
  const [dirty, setDirty] = useState(false);
  const edit = <T,>(set: (v: T) => void) => (v: T) => { set(v); setDirty(true); setState("idle"); };

  const supports = (cap: string) => props.features.length === 0 || props.features.includes(cap);
  const unsupported = (cap: string) => (supports(cap) ? undefined : "No device of this User reports this capability.");

  const draftShared: SharedPolicy = { ...initialShared, mode, blockedBehaviour, apps: listed, showSystemApps: sharedSystem, alwaysOnApps: sharedAlwaysOn };
  const draftUser: UserPolicy = {
    ...initialUser,
    whitelist, blacklist,
    showSystemApps: userSystem === "inherit" ? undefined : userSystem === "on",
    alwaysOnApps: ownAlwaysOn ? userAlwaysOn : undefined,
  };
  const effective = mergePolicy(draftShared, isShared ? { version: 0 } : draftUser);

  const known = new Set(props.apps.map((a) => a.id));
  const unknown = [...new Set([...listed, ...whitelist, ...blacklist, ...sharedAlwaysOn, ...userAlwaysOn])].filter((id) => !known.has(id));
  const q = query.trim().toLowerCase();
  // Apps named in the policy but never reported stay visible, so they can be removed.
  const rows: Row[] = [...props.apps, ...unknown.map((id): Row => ({ id, label: id, launchable: true, system: false, unknown: true }))]
    .filter((a) => a.launchable || (a.system && effective.showSystemApps))
    .filter((a) => !q || a.label.toLowerCase().includes(q) || a.id.toLowerCase().includes(q));

  const choiceOf = (id: string): Choice => (blacklist.includes(id) ? "block" : whitelist.includes(id) ? "allow" : "inherit");
  function setChoice(id: string, c: Choice) {
    edit(setWhitelist)(toggle(whitelist, id, c === "allow"));
    setBlacklist(toggle(blacklist, id, c === "block"));
  }

  async function save() {
    setState("saving");
    const { version: _v, ...doc } = isShared ? { ...initialShared } : { ...initialUser };
    void _v;
    const body: Record<string, unknown> = isShared
      ? { ...doc, mode, blockedBehaviour, apps: listed, showSystemApps: sharedSystem, alwaysOnApps: sharedAlwaysOn }
      : { ...doc, whitelist, blacklist, showSystemApps: draftUser.showSystemApps, alwaysOnApps: draftUser.alwaysOnApps };
    for (const k of Object.keys(body)) if (body[k] === undefined) delete body[k];
    const url = isShared ? "/api/admin/policy/shared" : `/api/admin/policy/users/${(props as { userId: string }).userId}`;
    const res = await fetch(url, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    if (res.ok) {
      setState("saved");
      setDirty(false);
      router.refresh();
    } else {
      setState("error");
    }
  }

  const listHeader = mode === "whitelist" ? "Allowed" : "Blocked";
  return (
    <div className="editor">
      <fieldset>
        <legend>{isShared ? "Shared policy" : "Overrides for this User"}</legend>
        {isShared ? (
          <>
            <label>
              Mode{" "}
              <select value={mode} disabled={!supports("app_block")} onChange={(e) => edit(setMode)(e.target.value as "whitelist" | "blacklist")}>
                <option value="whitelist">Whitelist: only listed apps are allowed</option>
                <option value="blacklist">Blacklist: listed apps are blocked</option>
              </select>
            </label>
            <label>
              Blocked apps are{" "}
              <select value={blockedBehaviour} onChange={(e) => edit(setBlockedBehaviour)(e.target.value as "hidden" | "greyed")}>
                <option value="hidden" disabled={!supports("app_hide")}>hidden from the home screen</option>
                <option value="greyed" disabled={!supports("app_suspend")}>greyed out (suspended)</option>
              </select>
            </label>
            <label title={unsupported("show_system_apps")}>
              <input type="checkbox" checked={sharedSystem} disabled={!supports("show_system_apps")} onChange={(e) => edit(setSharedSystem)(e.target.checked)} /> Show system apps
            </label>
          </>
        ) : (
          <>
            <p className="muted">
              Shared policy: {draftShared.mode ?? "whitelist"}, blocked apps are {draftShared.blockedBehaviour ?? "hidden"}. Set on the <Link href="/policy">Policy</Link> page.
            </p>
            <label title={unsupported("show_system_apps")}>
              Show system apps{" "}
              <select value={userSystem} disabled={!supports("show_system_apps")} onChange={(e) => edit(setUserSystem)(e.target.value as Tri)}>
                <option value="inherit">Follow shared ({initialShared.showSystemApps ? "on" : "off"})</option>
                <option value="on">On</option>
                <option value="off">Off</option>
              </select>
            </label>
            <label title={unsupported("always_on_apps")}>
              <input type="checkbox" checked={ownAlwaysOn} disabled={!supports("always_on_apps")} onChange={(e) => edit(setOwnAlwaysOn)(e.target.checked)} /> Use this User&apos;s own always-on list instead of the shared one
            </label>
          </>
        )}
      </fieldset>

      <div className="tools">
        <input type="search" placeholder="Search apps" value={query} onChange={(e) => setQuery(e.target.value)} />
        {isShared && (
          <>
            <button type="button" className="secondary" onClick={() => edit(setListed)([...new Set([...listed, ...rows.map((r) => r.id)])])}>Select shown</button>
            <button type="button" className="secondary" onClick={() => edit(setListed)(listed.filter((id) => !rows.some((r) => r.id === id)))}>Clear shown</button>
          </>
        )}
      </div>
      {props.apps.length === 0 && <p className="muted">No device has reported its apps yet. They appear here after a paired device syncs.</p>}

      <table>
        <thead>
          <tr>
            <th>App</th>
            {isShared ? <th>{listHeader}</th> : <><th>For this User</th><th>Result</th></>}
            <th title={unsupported("always_on_apps")}>Always on</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((a) => {
            const access = appAccess(effective, a.id);
            const alwaysOnList = isShared ? sharedAlwaysOn : userAlwaysOn;
            return (
              <tr key={a.id}>
                <td>
                  {a.label}
                  {a.label !== a.id && <small className="muted"> {a.id}</small>}
                  {a.unknown && <small className="muted"> (not reported by any device)</small>}
                  {!a.launchable && <small className="muted"> system</small>}
                </td>
                {isShared ? (
                  <td><input type="checkbox" aria-label={`${listHeader}: ${a.label}`} checked={listed.includes(a.id)} onChange={(e) => edit(setListed)(toggle(listed, a.id, e.target.checked))} /></td>
                ) : (
                  <>
                    <td>
                      <select aria-label={`For this User: ${a.label}`} value={choiceOf(a.id)} onChange={(e) => setChoice(a.id, e.target.value as Choice)}>
                        <option value="inherit">Follow shared</option>
                        <option value="allow">Always allow</option>
                        <option value="block">Always block</option>
                      </select>
                    </td>
                    <td><span className={`badge ${access}`}>{access}</span></td>
                  </>
                )}
                <td>
                  <input
                    type="checkbox"
                    aria-label={`Always on: ${a.label}`}
                    checked={alwaysOnList.includes(a.id)}
                    disabled={!supports("always_on_apps") || (!isShared && !ownAlwaysOn)}
                    onChange={(e) => edit(isShared ? setSharedAlwaysOn : setUserAlwaysOn)(toggle(alwaysOnList, a.id, e.target.checked))}
                  />
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {rows.length === 0 && props.apps.length > 0 && <p className="muted">No apps match.</p>}

      <div className="actions">
        <button onClick={save} disabled={!dirty || state === "saving"}>{state === "saving" ? "Saving…" : "Save"}</button>
        {state === "saved" && <span className="ok">Saved. Online devices update within a few seconds; offline ones at their next sync.</span>}
        {state === "error" && <span className="error">Could not save.</span>}
        {dirty && state !== "saving" && <span className="muted">Unsaved changes</span>}
      </div>
    </div>
  );
}
