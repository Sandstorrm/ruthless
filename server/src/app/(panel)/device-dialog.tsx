"use client";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { Icon } from "@/app/icons";
import { Modal } from "@/app/confirm-dialog";
import { SaveBar, Segmented } from "@/app/controls";
import { DockLink } from "@/app/dock-link";
import { EXIT_MS } from "@/app/linger";
import { needsText } from "@/lib/needs-dock";
import { Dropdown } from "@/app/dropdown";
import { LiveBlobs } from "@/app/hero-blobs";
import { useScrollEdges } from "@/app/scroll-edges";
import { useViewSlide } from "@/app/view-slide";
import { ToastProvider, useToast } from "@/app/toast";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";
import { ago } from "@/lib/ago";
import { versionName } from "@/lib/version-name";
import type { DeviceCard } from "@/lib/panel";
import { ForgetDeviceButton } from "./forget-device-button";
import { RemoveDeviceButton } from "./remove-device-button";
import { TypeSignInButton } from "./type-sign-in-button";
import { UpdateGuardButton } from "./update-guard-button";
import { JumpLink, ReturnHere } from "@/app/jump";

/** Whether Quick sign in is switched on, and which of its email and password are saved. */
export type SignInState = { enabled: boolean; email: boolean; password: boolean };

type Current = { app: string | null; label?: string; screenOn?: boolean };

/** What the Server says when a live action cannot run (`error` of its answer). */
const WHY: Record<string, string> = {
  offline: "The device is offline.",
  timeout: "The device did not answer in time.",
  refused: "This Guard is too old for that. Update it first.",
  failed: "The device could not do it.",
};

const POLL_APP_MS = 4_000;
/** What was last in front of each device, so a popup opened again says it at once. */
const lastFront = new Map<string, Current>();
const WATCH_PAUSE_MS = 1_500;
const ICON_LABELS: Record<DeviceIcon, string> = { phone: "Phone", tablet: "Tablet", laptop: "Laptop", desktop: "Desktop" };

/**
 * What opens when a device card is clicked. A header says which device it is and how it is doing. There are two tabs, and it
 * always opens on Live: the app in front, a screenshot while watching, find it, Quick sign in (greyed, with the reason, when
 * the device cannot be reached). Settings has the name, type, which User it belongs to, the Guard and removal. The body is
 * only mounted while the dialog is open, so nothing polls while it is closed.
 *
 * Name, type and User are edits like those of the policy screen: they change a draft, and the unsaved-changes snackbar
 * saves or discards them together. Closing the dialog drops them. A modal covers the page, and so its snackbars: the dialog has a
 * dock of its own (a nested ToastProvider), where the save bar and every status message of the dialog appear, as toasts.
 */
export function DeviceDialog({ device: d, signIn, open, startTab, onClose }: { device: DeviceCard; signIn: SignInState; open: boolean; /** The tab to open on, when Return brings you back. */ startTab?: "live" | "settings"; onClose: () => void }) {
  const router = useRouter();
  const body = useScrollEdges<HTMLDivElement>();
  const live = d.online && d.removalRequestedAt === null && d.features.includes("current_app");
  const [tab, setTab] = useState<"live" | "settings" | undefined>(undefined);
  // Always Live first; Return brings you back to the tab you left.
  const shown = tab ?? startTab ?? "live";
  const view = useViewSlide<HTMLDivElement>(shown, ["live", "settings"]);
  const noLive = d.removalRequestedAt !== null ? "This device is being removed, so the live tools are off."
    : !d.online ? "The device is offline. Watching the screen, Find it and Quick sign in work while it is online."
    : "This Guard is too old for the live tools. Update the Guard app on the device.";
  // The same in a few words, for the empty screen.
  const noLiveShort = d.removalRequestedAt !== null ? "Being removed" : !d.online ? "Device offline" : "Guard needs an update";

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
    if (!open) { setDraft({}); setState("idle"); setTab(undefined); return; }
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
        <span className={d.online ? "chip ok" : "chip"}>{d.online && <span className="dot" />}{d.online ? (d.docked ? "Docked" : "Online") : "Offline"}</span>
        {d.batteryPercent !== undefined && <span className="chip">{d.batteryPercent}%{d.charging ? " charging" : ""}</span>}
        {d.outdated && <span className="chip warn">Out of date</span>}
        {d.needsDock.length > 0 && <span className="chip warn">Needs a Dock</span>}
        {d.notice && <span className="chip warn">Needs you</span>}
        {d.removalRequestedAt !== null && <span className="chip warn">Removal pending</span>}
      </div>
    </>
  );
  return (
    <Modal open={open} title={d.name} header={header} onClose={onClose} className="device-dialog">
      {open && (
        <ReturnHere value={{ key: `device:${d.id}`, label: d.name, data: { tab: shown } }}>
        <ToastProvider>
          <div className="dd-tabs">
            <Segmented name={`dd-tab-${d.id}`} label="Device view" value={shown} onChange={setTab} options={[{ value: "live", label: "Live" }, { value: "settings", label: "Settings" }]} />
          </div>
          <div className="dd-body scrolls" ref={body}>
            {d.notice && <p className="pair-note" role="status">{d.notice}</p>}
            <div className="view dd-view" ref={view}>
              {shown === "live"
                ? live ? <LiveSection deviceId={d.id} name={d.name} canScreenshot={d.features.includes("screenshot")} needsUsage={d.needsDock.includes("usage_access")} docked={d.docked} icon={d.icon} signIn={signIn} onClose={onClose} /> : <LiveOff why={noLive} short={noLiveShort} icon={d.icon} />
                : <DeviceSettings device={d} name={name} icon={icon} userId={userId} users={users} onEdit={edit} onClose={onClose} />}
            </div>
          </div>
          <SaveBar visible={dirty || state === "saving" || state === "error"} status={state === "error" ? "error" : state === "saving" ? "saving" : "dirty"} onDiscard={discard} onSave={save} />
        </ToastProvider>
        </ReturnHere>
      )}
    </Modal>
  );
}

/**
 * Where the device's screen shows. The box itself starts and stops watching: it holds no button, only a small line saying
 * what a tap does, or why it does nothing. Before there is a picture it is about the shape of the screen.
 */
function ScreenFrame({ icon, shot, name, watching = false, off, onToggle }: { icon: DeviceIcon; shot?: string | null; name?: string; watching?: boolean; /** Why it cannot be used, in a few words; the reason in full is written below it. */ off?: string; onToggle?: () => void }) {
  // While the first picture is on its way the spinner says so, and there is no line.
  const hint = off ?? (watching ? (shot ? "Tap to stop" : null) : shot ? "Tap to watch again" : "Tap to watch");
  return (
    <button type="button" className={["live-frame", shot ? "shot" : icon === "phone" && "phone"].filter(Boolean).join(" ")} disabled={off !== undefined} onClick={onToggle} aria-label={hint ? undefined : "Stop watching"}>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      {shot && <img src={shot} alt={`Screenshot of ${name}`} />}
      {!shot && <LiveBlobs still={off !== undefined} />}
      {watching && !shot && off === undefined && <span className="loader" />}
      {hint && <span>{hint}</span>}
    </button>
  );
}

/** The live tools while they cannot be used: still in sight, greyed, with the reason. */
function LiveOff({ why, short, icon }: { why: string; short: string; icon: DeviceIcon }) {
  return (
    <>
      <ScreenFrame icon={icon} off={short} />
      <div className="dd-toolbar">
        <button className="secondary" disabled><Icon name="bell" />Find it</button>
      </div>
      <small className="why">{why}</small>
    </>
  );
}

/** The live tools for one tablet (spec: Live tools). Nothing is stored: a screenshot lives in this page. */
function LiveSection({ deviceId, name, canScreenshot, needsUsage, docked, icon, signIn, onClose }: { deviceId: string; name: string; canScreenshot: boolean; /** Without usage access the device cannot tell what is in front, and would say Home screen. */ needsUsage: boolean; docked: boolean; icon: DeviceIcon; signIn: SignInState; onClose: () => void }) {
  /** undefined while the first answer is awaited, null when the tablet could not say. */
  const [current, setCurrent] = useState<Current | null | undefined>(() => lastFront.get(deviceId));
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
    if (!res?.ok) return setCurrent(null);
    const answer = (await res.json()) as Current;
    lastFront.set(deviceId, answer);
    setCurrent(answer);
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

  /** What is in front, or null while it is loading or the tablet could not say. */
  const where = !current ? null : !current.screenOn && current.screenOn !== undefined ? "Screen off" : needsUsage ? null : current.app === null ? "Home screen" : current.label ?? current.app;

  return (
    <>
      {/* The line is there from the first frame of the popup, so nothing drops in once it has opened. */}
      {where ? <strong className="dd-front">{where}</strong> : !needsUsage && <span className="dd-front muted">{current === undefined ? "Checking the screen…" : "The screen is not known"}</span>}
      {needsUsage && <small className="why">Which app is in front is not known. Plug this device into a <DockLink onClick={onClose} /> once to set that up.</small>}
      <ScreenFrame icon={icon} shot={shot} name={name} watching={watching} off={canScreenshot ? undefined : "Screenshots not set up"} onToggle={() => setWatching((w) => !w)} />
      {!canScreenshot && <small className="why">Screenshots are not set up on this device. Plug it into a <DockLink onClick={onClose} /> once to set them up.</small>}
      <div className="dd-toolbar">
        <button className={finding ? "secondary on" : "secondary"} onClick={() => findIt(finding)}><Icon name="bell" />{finding ? "Stop sound" : "Find it"}</button>
        {!signIn.enabled && <JumpLink className="secondary" href="/settings#quick-sign-in" onClick={onClose} title="Quick sign in is off. Open Settings to switch it on."><Icon name="keyboard" />Sign in</JumpLink>}
      </div>
      {signIn.enabled && (signIn.email || signIn.password) && (
        <div className="live-signin">
          <strong>Quick sign in</strong>
          {docked ? (
            <>
              <small>Tap into the field on the device, then press the button.{canScreenshot && " Tap the screen above to see it first."}</small>
              <div className="dd-toolbar">
                {signIn.email && <TypeSignInButton deviceId={deviceId} name={name} kind="email" />}
                {signIn.password && <TypeSignInButton deviceId={deviceId} name={name} kind="password" />}
              </div>
            </>
          ) : (
            <small>Typing needs the device in a <DockLink onClick={onClose} /> that is online.</small>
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
  // Let the dialog leave first, so it is not in the picture that gets animated.
  await new Promise((r) => setTimeout(r, EXIT_MS + 40));
  start(landed);
}

type Say = { message: string; ok: boolean } | null;

/** The rows of the Settings tab. Name, type and User only edit the draft (see DeviceDialog); the Guard update and removal act at once. */
function DeviceSettings({ device: d, name, icon, userId, users, onEdit, onClose }: {
  device: DeviceCard; name: string; icon: DeviceIcon; userId: string; users: { id: string; name: string }[] | null;
  onEdit: (change: { name?: string; icon?: DeviceIcon; userId?: string }) => void;
  onClose: () => void;
}) {
  const canUpdate = d.outdated && d.latestVersion !== null && d.removalRequestedAt === null;

  return (
    <>
      {d.needsDock.length > 0 && d.removalRequestedAt === null && (
        <div className="dd-rows">
          <div className="dd-row">
            <div className="dd-label"><strong>Needs a Dock</strong><small>It was set up without one, and is still missing {needsText(d.needsDock)}. Plug it into a <DockLink onClick={onClose} /> once and tap Allow if it asks.</small></div>
          </div>
        </div>
      )}
      <div className="dd-rows">
        <div className="dd-row dd-name">
          <label className="field"><input value={name} onChange={(e) => onEdit({ name: e.target.value })} placeholder=" " maxLength={100} required autoComplete="off" /><span>Name</span></label>
        </div>

        <div className="dd-row">
          <div className="dd-label"><strong>Type</strong></div>
          <Dropdown label="Device type" value={icon} onChange={(v) => onEdit({ icon: v })} options={DEVICE_ICONS.map((k) => ({ value: k, label: ICON_LABELS[k] }))} />
        </div>

        <div className="dd-row">
          <div className="dd-label"><strong>User</strong><small>Changing it moves the device and its logs.</small></div>
          {users === null ? <span className="loader" /> : (
            <Dropdown label="User" value={userId} onChange={(v) => onEdit({ userId: v })} options={users.map((u) => ({ value: u.id, label: u.name }))} />
          )}
        </div>

        <div className="dd-row">
          <div className="dd-label"><strong>Guard</strong><small>{d.version !== null ? `v${versionName(d.version)}${d.outdated && d.latestVersion !== null ? `, v${versionName(d.latestVersion)} is available` : ", up to date"}` : "Version not known"}</small></div>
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
