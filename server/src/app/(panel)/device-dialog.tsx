"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { Icon } from "@/app/icons";
import { Modal } from "@/app/confirm-dialog";
import { SaveBar, Segmented } from "@/app/controls";
import { ToastProvider, useToast } from "@/app/toast";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";
import { ago } from "@/lib/ago";
import type { DeviceCard } from "@/lib/panel";
import { ForgetDeviceButton } from "./forget-device-button";
import { RemoveDeviceButton } from "./remove-device-button";
import { TypeSignInButton } from "./type-sign-in-button";
import { UpdateGuardButton } from "./update-guard-button";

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
 * What opens when a device card is clicked. A header says which device it is and how it is doing. For an online device
 * there are two tabs: Live (the app in front, a screenshot while watching, find it, Quick sign in) and Settings (name,
 * type, which User it belongs to, the Guard, removal). An offline device only has Settings. The body is only mounted
 * while the dialog is open, so nothing polls while it is closed.
 *
 * Name, type and User are edits like those of the policy screen: they change a draft, and the unsaved-changes snackbar
 * saves or discards them together. Closing the dialog drops them. A modal covers the page, and so its snackbars: the dialog has a
 * dock of its own (a nested ToastProvider), where the save bar and every status message of the dialog appear, as toasts.
 */
export function DeviceDialog({ device: d, signIn, open, onClose }: { device: DeviceCard; signIn: SignInState; open: boolean; onClose: () => void }) {
  const router = useRouter();
  const live = d.online && d.removalRequestedAt === null && d.features.includes("current_app");
  const [tab, setTab] = useState<"live" | "settings">("live");
  const shown = live ? tab : "settings";

  // The draft holds only what was changed; anything missing is what the device has now.
  const [draft, setDraft] = useState<{ name?: string; icon?: DeviceIcon; userId?: string }>({});
  const [state, setState] = useState<"idle" | "saving" | "error" | "saved">("idle");
  const [users, setUsers] = useState<{ id: string; name: string }[] | null>(null);
  const name = draft.name ?? d.name;
  const icon = draft.icon ?? d.icon;
  const userId = draft.userId ?? d.userId;
  const changed = name.trim() !== d.name || icon !== d.icon || userId !== d.userId;
  const dirty = changed && state !== "saved";

  const edit = (change: typeof draft) => { setDraft((x) => ({ ...x, ...change })); setState("idle"); };
  const discard = () => { setDraft({}); setState("idle"); };

  // Closing the dialog drops whatever was not saved; opening it reads the Users.
  useEffect(() => {
    if (!open) { setDraft({}); setState("idle"); setTab("live"); return; }
    let alive = true;
    void fetch("/api/admin/users", { cache: "no-store" }).then((r) => (r.ok ? r.json() : null)).catch(() => null).then((body: { users: { id: string; name: string }[] } | null) => {
      if (alive) setUsers(body?.users ?? []);
    });
    return () => { alive = false; };
  }, [open]);

  async function save() {
    if (!name.trim()) return setState("error");
    setState("saving");
    const body = { ...(name.trim() !== d.name && { name: name.trim() }), ...(icon !== d.icon && { icon }), ...(userId !== d.userId && { userId }) };
    const res = await fetch(`/api/admin/devices/${d.id}`, { method: "PATCH", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).catch(() => null);
    if (!res?.ok) return setState("error");
    setState("saved");
    if (body.userId) {
      onClose();
      await flyToNewOwner(d.id, () => router.refresh());
    } else router.refresh();
  }

  const facts = [d.osVersion ?? undefined, `Paired ${ago(d.pairedAt)}`, d.online || d.lastSeenAt === null ? undefined : `Seen ${ago(d.lastSeenAt)}`].filter(Boolean).join(" · ");
  const header = (
    <>
      <header className="dd-head">
        <span className="device-icon"><Icon name={d.icon} /></span>
        <div className="dd-title">
          <h2>{d.name}</h2>
          {open && <span className="meta" suppressHydrationWarning>{facts}</span>}
        </div>
        <button type="button" className="icon-btn" aria-label="Close" onClick={onClose}><Icon name="close" /></button>
      </header>
      <div className="dd-chips">
        <span className={d.docked || d.online ? "chip ok" : "chip"}>{(d.docked || d.online) && <span className="dot" />}{d.docked ? "Docked" : d.online ? "Online" : "Offline"}</span>
        {d.batteryPercent !== undefined && <span className="chip">{d.batteryPercent}%{d.charging ? " charging" : ""}</span>}
        {d.outdated && <span className="chip warn">Out of date</span>}
        {d.removalRequestedAt !== null && <span className="chip warn">Removal pending</span>}
      </div>
    </>
  );
  return (
    <Modal open={open} title={d.name} header={header} onClose={onClose} className="device-dialog">
      {open && (
        <ToastProvider>
          {live && (
            <div className="dd-tabs">
              <Segmented name={`dd-tab-${d.id}`} label="Device view" value={shown} onChange={setTab} options={[{ value: "live", label: "Live" }, { value: "settings", label: "Settings" }]} />
            </div>
          )}
          <div className="dd-body">
            {shown === "live"
              ? <LiveSection deviceId={d.id} name={d.name} canScreenshot={d.features.includes("screenshot")} docked={d.docked} signIn={signIn} onClose={onClose} />
              : <DeviceSettings device={d} name={name} icon={icon} userId={userId} users={users} onEdit={edit} />}
          </div>
          <SaveBar visible={dirty || state === "saving" || state === "error"} status={state === "error" ? "error" : state === "saving" ? "saving" : "dirty"} onDiscard={discard} onSave={save} />
        </ToastProvider>
      )}
    </Modal>
  );
}

/** The live tools for one tablet (spec: Live tools). Nothing is stored: a screenshot lives in this page. */
function LiveSection({ deviceId, name, canScreenshot, docked, signIn, onClose }: { deviceId: string; name: string; canScreenshot: boolean; docked: boolean; signIn: SignInState; onClose: () => void }) {
  /** undefined while the first answer is awaited, null when the tablet could not say. */
  const [current, setCurrent] = useState<Current | null | undefined>(undefined);
  const [shot, setShot] = useState<string | null>(null);
  const toast = useToast();
  const [watching, setWatching] = useState(false);
  const [finding, setFinding] = useState(false);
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
    if (!res?.ok) { toast(await why(res, "Could not get a screenshot.")); return false; }
    const url = URL.createObjectURL(await res.blob());
    if (shotRef.current) URL.revokeObjectURL(shotRef.current);
    shotRef.current = url;
    setShot(url);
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

  async function findIt(stop: boolean) {
    const res = await fetch(`/api/admin/devices/${deviceId}/find-it${stop ? "?stop=1" : ""}`, { method: "POST" }).catch(() => null);
    if (!res?.ok) return toast(await why(res, "Could not play the sound."));
    findingRef.current = !stop;
    setFinding(!stop);
  }

  /** What is in front, or nothing at all while it is loading or the tablet could not say. */
  const where = !current ? null : !current.screenOn && current.screenOn !== undefined ? "Screen off" : current.app === null ? "Home screen" : current.label ?? current.app;

  return (
    <>
      {where && <strong className="dd-front">{where}</strong>}
      {shot && (
        <div className="live-shot" aria-live="polite">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src={shot} alt={`Screenshot of ${name}`} />
        </div>
      )}
      <div className="dd-toolbar">
        <button className={watching ? "secondary on" : "secondary"} disabled={!canScreenshot} title={canScreenshot ? "Show the tablet's screen, refreshed every second or two" : "Screenshots are not set up on this tablet yet"} onClick={() => setWatching((w) => !w)}><Icon name="eye" />{watching ? "Stop watching" : "Watch"}</button>
        <button className={finding ? "secondary on" : "secondary"} onClick={() => findIt(finding)}><Icon name="bell" />{finding ? "Stop sound" : "Find it"}</button>
        {!signIn.enabled && <Link className="secondary" href="/settings#quick-sign-in" onClick={onClose} title="Quick sign in is off. Open Settings to switch it on."><Icon name="keyboard" />Sign in</Link>}
      </div>
      {signIn.enabled && (signIn.email || signIn.password) && (
        <div className="live-signin">
          <strong>Quick sign in</strong>
          {docked ? (
            <>
              <small>Tap into the field on the tablet, then press the button. Use Watch to see it first.</small>
              <div className="dd-toolbar">
                {signIn.email && <TypeSignInButton deviceId={deviceId} name={name} kind="email" />}
                {signIn.password && <TypeSignInButton deviceId={deviceId} name={name} kind="password" />}
              </div>
            </>
          ) : (
            <small>Typing needs the tablet in a Dock that is online.</small>
          )}
        </div>
      )}
    </>
  );
}

/** Reads the panel again inside a view transition, and holds it until the device's card has landed under its new User (or is gone from this page). */
async function flyToNewOwner(deviceId: string, refresh: () => void): Promise<void> {
  const start = (document as Document & { startViewTransition?: (update: () => Promise<void>) => unknown }).startViewTransition?.bind(document);
  const cardOf = () => document.getElementById(`device-${deviceId}`);
  const from = cardOf()?.parentElement;
  const landed = async () => {
    refresh();
    for (let waited = 0; waited < 3000; waited += 50) {
      await new Promise((r) => setTimeout(r, 50));
      const now = cardOf();
      if (!now || now.parentElement !== from) return;
    }
  };
  if (!start) return void refresh();
  // One frame for the dialog to close, so it is not in the picture that gets animated.
  await new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r)));
  start(landed);
}

type Say = { message: string; ok: boolean } | null;

/** The rows of the Settings tab. Name, type and User only edit the draft (see DeviceDialog); the Guard update and removal act at once. */
function DeviceSettings({ device: d, name, icon, userId, users, onEdit }: {
  device: DeviceCard; name: string; icon: DeviceIcon; userId: string; users: { id: string; name: string }[] | null;
  onEdit: (change: { name?: string; icon?: DeviceIcon; userId?: string }) => void;
}) {
  const canUpdate = d.outdated && d.latestVersion !== null && d.removalRequestedAt === null;

  return (
    <>
      <div className="dd-rows">
        <div className="dd-row dd-name">
          <label className="field"><input value={name} onChange={(e) => onEdit({ name: e.target.value })} placeholder=" " maxLength={100} required autoComplete="off" /><span>Name</span></label>
        </div>

        <div className="dd-row">
          <div className="dd-label"><strong>Type</strong></div>
          <select className="dd-select" aria-label="Device type" value={icon} onChange={(e) => onEdit({ icon: e.target.value as DeviceIcon })}>
            {DEVICE_ICONS.map((k) => <option key={k} value={k}>{ICON_LABELS[k]}</option>)}
          </select>
        </div>

        <div className="dd-row">
          <div className="dd-label"><strong>User</strong><small>Changing it moves the device and its logs.</small></div>
          {users === null ? <span className="loader" /> : (
            <select className="dd-select" aria-label="User" value={userId} onChange={(e) => onEdit({ userId: e.target.value })}>
              {users.map((u) => <option key={u.id} value={u.id}>{u.name}</option>)}
            </select>
          )}
        </div>

        <div className="dd-row">
          <div className="dd-label"><strong>Guard</strong><small>{d.version !== null ? `v${d.version}${d.outdated && d.latestVersion !== null ? `, v${d.latestVersion} is available` : ", up to date"}` : "Version not known"}</small></div>
          {canUpdate && <UpdateGuardButton deviceId={d.id} name={d.name} version={d.latestVersion!} />}
        </div>
      </div>

      <div className="dd-row dd-danger">
        <div className="dd-label">
          <strong>{d.removalRequestedAt !== null ? "Removal pending" : "Remove device"}</strong>
          <small>{d.removalRequestedAt !== null ? "Waiting for it to remove its Guard." : "Its Guard uninstalls itself and the device leaves this User. Logs stay."}</small>
        </div>
        {d.removalRequestedAt !== null
          ? <ForgetDeviceButton deviceId={d.id} name={d.name} />
          : <RemoveDeviceButton deviceId={d.id} name={d.name} online={d.online} label="Remove" />}
      </div>
    </>
  );
}
