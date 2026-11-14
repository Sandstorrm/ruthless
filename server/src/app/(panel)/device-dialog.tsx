"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { Icon } from "@/app/icons";
import { Modal } from "@/app/confirm-dialog";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";
import { ago } from "@/lib/ago";
import type { DeviceCard } from "@/lib/panel";
import { ForgetDeviceButton } from "./forget-device-button";
import { RemoveDeviceButton } from "./remove-device-button";
import { TypeSignInButton } from "./type-sign-in-button";

/** Whether Quick sign in is switched on, and which of its email and password are saved. */
export type SignInState = { enabled: boolean; email: boolean; password: boolean };

type Current = { app: string | null; label?: string; screenOn?: boolean };

/** What the Server says when a live action cannot run (`error` of its answer). */
const WHY: Record<string, string> = {
  offline: "The tablet is offline.",
  timeout: "The tablet did not answer in time.",
  refused: "This Guard is too old for that. Update it first.",
  failed: "The tablet could not do it.",
};

const POLL_APP_MS = 4_000;
const WATCH_PAUSE_MS = 1_500;
const ICON_LABELS: Record<DeviceIcon, string> = { phone: "Phone", tablet: "Tablet", laptop: "Laptop", desktop: "Desktop" };

/**
 * What opens when a device card is clicked: the live tools for an online device (the app in front, a screenshot, the
 * find-it sound, Quick sign in), and below them what can be changed about the device: its name and icon, which User it
 * belongs to, and removing it. The body is only mounted while the dialog is open, so nothing polls while it is closed.
 */
export function DeviceDialog({ device, signIn, open, onClose }: { device: DeviceCard; signIn: SignInState; open: boolean; onClose: () => void }) {
  const live = device.online && device.removalRequestedAt === null && device.features.includes("current_app");
  return (
    <Modal open={open} title={device.name} onClose={onClose} wide>
      {open && (
        <>
          {live && <LiveSection deviceId={device.id} name={device.name} canScreenshot={device.features.includes("screenshot")} docked={device.docked} signIn={signIn} onClose={onClose} />}
          <DeviceSettings device={device} onClose={onClose} />
          <div className="card-actions"><button type="button" className="link" onClick={onClose}>Close</button></div>
        </>
      )}
    </Modal>
  );
}

/** The live tools for one tablet (spec: Live tools). Nothing is stored: a screenshot lives in this page. */
function LiveSection({ deviceId, name, canScreenshot, docked, signIn, onClose }: { deviceId: string; name: string; canScreenshot: boolean; docked: boolean; signIn: SignInState; onClose: () => void }) {
  /** undefined while the first answer is awaited, null when the tablet could not say. */
  const [current, setCurrent] = useState<Current | null | undefined>(undefined);
  const [shot, setShot] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [watching, setWatching] = useState(false);
  const [finding, setFinding] = useState(false);
  /** What the last Type email or Type password said. */
  const [typed, setTyped] = useState<{ message: string; ok: boolean } | null>(null);
  const openRef = useRef(true);
  const watchRef = useRef(false);
  const shotRef = useRef<string | null>(null);
  const findingRef = useRef(false);

  const why = async (res: Response | null, fallback: string) => {
    const body = (await res?.json().catch(() => ({}))) as { error?: string; message?: string; detail?: string };
    return body.detail && body.error === "failed" ? body.detail : body.message ?? (body.error && WHY[body.error]) ?? fallback;
  };

  const readApp = useCallback(async () => {
    const res = await fetch(`/api/admin/devices/${deviceId}/current-app`, { method: "POST" }).catch(() => null);
    if (!openRef.current) return;
    // The error line belongs to the buttons; this poll must not clear it.
    if (res?.ok) setCurrent((await res.json()) as Current); else setCurrent(null);
  }, [deviceId]);

  const takeShot = useCallback(async (): Promise<boolean> => {
    const res = await fetch(`/api/admin/devices/${deviceId}/screenshot`, { method: "POST" }).catch(() => null);
    if (!openRef.current) return false;
    if (!res?.ok) { setError(await why(res, "Could not get a screenshot.")); return false; }
    const url = URL.createObjectURL(await res.blob());
    if (shotRef.current) URL.revokeObjectURL(shotRef.current);
    shotRef.current = url;
    setShot(url);
    setError(null);
    return true;
  }, [deviceId]);

  // The app in front, while the dialog is open (this section only exists then). When it goes: stop the sound, free the screenshot.
  useEffect(() => {
    openRef.current = true;
    void readApp();
    const t = setInterval(readApp, POLL_APP_MS);
    return () => {
      openRef.current = false;
      clearInterval(t);
      if (findingRef.current) void fetch(`/api/admin/devices/${deviceId}/find-it?stop=1`, { method: "POST" }).catch(() => null);
      if (shotRef.current) { URL.revokeObjectURL(shotRef.current); shotRef.current = null; }
    };
  }, [deviceId, readApp]);

  // Watch: one screenshot after another until stopped, the dialog closes, or one fails.
  useEffect(() => {
    watchRef.current = watching;
    if (!watching) return;
    let alive = true;
    (async () => {
      while (alive && watchRef.current && openRef.current) {
        if (!(await takeShot())) break;
        await new Promise((r) => setTimeout(r, WATCH_PAUSE_MS));
      }
      if (alive) setWatching(false);
    })();
    return () => { alive = false; };
  }, [watching, takeShot]);

  async function once() {
    setBusy(true);
    await takeShot();
    setBusy(false);
  }

  async function findIt(stop: boolean) {
    const res = await fetch(`/api/admin/devices/${deviceId}/find-it${stop ? "?stop=1" : ""}`, { method: "POST" }).catch(() => null);
    if (!res?.ok) return setError(await why(res, "Could not play the sound."));
    setError(null);
    findingRef.current = !stop;
    setFinding(!stop);
  }

  const where = current === undefined ? undefined : current === null ? "Not known" : !current.screenOn && current.screenOn !== undefined ? "Screen off" : current.app === null ? "Home screen" : current.label ?? current.app;

  return (
    <section className="dialog-section">
      <p className="live-app">
        <span className="meta">In front</span>
        {where === undefined ? <span className="loader" /> : <strong>{where}</strong>}
        {current?.app && current.label && <span className="meta">{current.app}</span>}
      </p>
      <div className="live-shot" aria-live="polite">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        {shot ? <img src={shot} alt={`Screenshot of ${name}`} /> : <span>{canScreenshot ? "No screenshot yet." : "Screenshots are not set up on this tablet yet."}</span>}
      </div>
      {error && <p className="live-error" role="alert">{error}</p>}
      <div className="live-actions">
        <button className="secondary" disabled={busy || watching || !canScreenshot} onClick={once}>{busy ? <span className="loader" /> : <Icon name="camera" />}Screenshot</button>
        <button className={watching ? "secondary on" : "secondary"} disabled={!canScreenshot} onClick={() => setWatching((w) => !w)}>{watching ? "Stop watching" : "Watch"}</button>
        <button className={finding ? "secondary on" : "secondary"} onClick={() => findIt(finding)}><Icon name="bell" />{finding ? "Stop sound" : "Find it"}</button>
        {!signIn.enabled && <Link className="secondary" href="/settings#quick-sign-in" onClick={onClose} title="Quick sign in is off. Open Settings to switch it on."><Icon name="keyboard" />Sign in</Link>}
      </div>
      {signIn.enabled && (signIn.email || signIn.password) && (
        <div className="live-signin">
          <strong>Quick sign in</strong>
          {docked ? (
            <>
              <small>Tap into the field on the tablet, then press the button. Use Screenshot to see it first.</small>
              <div className="live-actions">
                {signIn.email && <TypeSignInButton deviceId={deviceId} name={name} kind="email" onResult={(message, ok) => setTyped({ message, ok })} />}
                {signIn.password && <TypeSignInButton deviceId={deviceId} name={name} kind="password" onResult={(message, ok) => setTyped({ message, ok })} />}
              </div>
              {typed && <small className={typed.ok ? "live-ok" : "live-error"} role={typed.ok ? "status" : "alert"}>{typed.message}</small>}
            </>
          ) : (
            <small>Typing needs the tablet in a Dock that is online.</small>
          )}
        </div>
      )}
    </section>
  );
}

type Say = { message: string; ok: boolean } | null;

/** Rename, icon, move to another User, the facts about the device, and removal. Messages show inside the dialog: a toast would sit behind it. */
function DeviceSettings({ device: d, onClose }: { device: DeviceCard; onClose: () => void }) {
  const router = useRouter();
  const [name, setName] = useState(d.name);
  const [icon, setIcon] = useState<DeviceIcon>(d.icon);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState<Say>(null);
  const [users, setUsers] = useState<{ id: string; name: string }[] | null>(null);
  const [target, setTarget] = useState("");
  const [moving, setMoving] = useState(false);
  const [moved, setMoved] = useState<Say>(null);

  useEffect(() => {
    let alive = true;
    void fetch("/api/admin/users", { cache: "no-store" }).then((r) => (r.ok ? r.json() : null)).catch(() => null).then((body: { users: { id: string; name: string }[] } | null) => {
      if (alive) setUsers(body?.users ?? []);
    });
    return () => { alive = false; };
  }, []);

  const owner = users?.find((u) => u.id === d.userId);
  const others = (users ?? []).filter((u) => u.id !== d.userId);
  const changed = name.trim() !== d.name || icon !== d.icon;
  const to = others.find((u) => u.id === target) ?? others[0];

  const patch = async (body: Record<string, string>): Promise<Say> => {
    const res = await fetch(`/api/admin/devices/${d.id}`, { method: "PATCH", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).catch(() => null);
    if (res?.ok) return { message: "", ok: true };
    const { error } = (await res?.json().catch(() => ({}))) as { error?: string };
    return { message: error === "unknown_user" ? "That User no longer exists." : error === "not_found" ? "This device is gone." : "Could not save that.", ok: false };
  };

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!changed || !name.trim()) return;
    setSaving(true);
    const r = await patch({ ...(name.trim() !== d.name && { name: name.trim() }), ...(icon !== d.icon && { icon }) });
    setSaving(false);
    setSaved(r?.ok ? { message: "Saved.", ok: true } : r);
    if (r?.ok) router.refresh();
  }

  async function move() {
    if (!to) return;
    setMoving(true);
    const r = await patch({ userId: to.id });
    setMoving(false);
    if (r?.ok) {
      router.refresh();
      onClose();
    } else setMoved(r);
  }

  const facts: [string, string][] = [
    ["User", owner?.name ?? "..."],
    ["Status", d.docked ? "Docked" : d.online ? "Online" : d.lastSeenAt === null ? "Not seen yet" : `Offline, seen ${ago(d.lastSeenAt)}`],
    ...(d.batteryPercent !== undefined ? [["Battery", `${d.batteryPercent}%${d.charging ? ", charging" : ""}`] as [string, string]] : []),
    ...(d.osVersion ? [["Android", d.osVersion] as [string, string]] : []),
    ...(d.version !== null ? [["Guard", `v${d.version}${d.outdated && d.latestVersion !== null ? `, v${d.latestVersion} is available` : ""}`] as [string, string]] : []),
    ["Paired", ago(d.pairedAt)],
  ];

  return (
    <section className="dialog-section">
      <h3>Device</h3>
      <form className="device-edit" onSubmit={save}>
        <label className="field"><input value={name} onChange={(e) => { setName(e.target.value); setSaved(null); }} placeholder=" " maxLength={100} required autoComplete="off" /><span>Name</span></label>
        <div className="device-kinds" role="radiogroup" aria-label="Device kind">
          {DEVICE_ICONS.map((k) => (
            <label key={k} className="device-kind">
              <input type="radio" name={`kind-${d.id}`} value={k} checked={icon === k} onChange={() => { setIcon(k); setSaved(null); }} />
              <span><Icon name={k} />{ICON_LABELS[k]}</span>
            </label>
          ))}
        </div>
        <div className="card-actions">
          {saved && <small className={saved.ok ? "live-ok" : "live-error"} role={saved.ok ? "status" : "alert"}>{saved.message}</small>}
          <button disabled={!changed || !name.trim() || saving}>{saving && <span className="loader" />}Save</button>
        </div>
      </form>

      <div className="device-move">
        <strong>Move to another User</strong>
        {users === null ? <span className="loader" /> : others.length === 0 ? (
          <small className="muted">There is no other User. Add one on Home first.</small>
        ) : (
          <>
            <div className="move-row">
              <label className="field select-field">
                <select value={to?.id ?? ""} onChange={(e) => { setTarget(e.target.value); setMoved(null); }}>
                  {others.map((u) => <option key={u.id} value={u.id}>{u.name}</option>)}
                </select>
                <span>User</span>
              </label>
              <button type="button" className="secondary" disabled={moving} onClick={move}>{moving ? <span className="loader" /> : <Icon name="swap" />}Move</button>
            </div>
            <small className="muted">It follows {to?.name}&apos;s policy from now on, and its logs move with it. {d.online ? "It reconnects by itself." : "It picks that up when it reconnects."}</small>
            {moved && <small className="live-error" role="alert">{moved.message}</small>}
          </>
        )}
      </div>

      <dl className="device-facts">
        {facts.map(([k, v]) => <div key={k}><dt>{k}</dt><dd suppressHydrationWarning>{v}</dd></div>)}
      </dl>

      <div className="device-danger">
        {d.removalRequestedAt !== null
          ? <><small className="muted">Waiting for this device to remove its Guard.</small><ForgetDeviceButton deviceId={d.id} name={d.name} /></>
          : <RemoveDeviceButton deviceId={d.id} name={d.name} online={d.online} label="Remove device" />}
      </div>
    </section>
  );
}
