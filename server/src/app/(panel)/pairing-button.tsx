"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { Modal } from "@/app/confirm-dialog";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { QrCode } from "@/app/qr-code";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { copyText } from "@/lib/clipboard";
import { needText } from "@/lib/dock-need";
import type { TabletCard } from "@/lib/dock-tablets";
import type { DockCard } from "@/lib/panel";
import { tabletName } from "./docks-ui";
import { DeviceTile } from "./device-tile";
import { RefreshTabletButton } from "./refresh-tablet-button";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";
import { guardApkUrl, isLoopback, pairingPayload } from "@/lib/server-url";

type Stage = "form" | "dock" | "token";
type Working = { serial: string; dockId: string; commandId: string; kind: "install" | "pair" };

const SETUP_ERRORS: Record<string, string> = {
  server_url_required: "The setup code needs a Server URL. Set it in Settings first.",
  server_url_loopback: "The Server URL only works on this machine, so a tablet could not download the Guard from it. Change it in Settings.",
  apk_missing: "This Server has no signed Guard APK to hand out.",
};

const ICON_LABELS: Record<DeviceIcon, string> = { phone: "Phone", tablet: "Tablet", laptop: "Laptop", desktop: "Desktop" };

/** Asks for the device's name and kind, then issues a one-time pairing token. The token is shown once and never stored in plain text. */
export function PairingButton({ userId, serverUrl, serverUrls, serverKey }: { userId: string; serverUrl?: string; serverUrls?: string[]; serverKey?: string }) {
  const toast = useToast();
  const router = useRouter();
  const tokenBox = useRef<HTMLDivElement>(null);
  // The devices this User had when the token was made. A device that shows up after that is the one that paired.
  const [before, setBefore] = useState<Set<string> | null>(null);
  const [open, setOpen] = useState(false);
  const [icon, setIcon] = useState<DeviceIcon>("phone");
  const [token, setToken] = useState<{ pairingToken: string; expiresAt: number } | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [view, setView] = useState<"pair" | "app" | "setup">("pair");
  // The setup wizard code is made on request, because it carries the Wi-Fi password.
  const [setup, setSetup] = useState<{ payload: string; wifi: boolean } | { error: string } | null>(null);
  const [stage, setStage] = useState<Stage>("form");
  const [docks, setDocks] = useState<DockCard[]>([]);
  const [working, setWorking] = useState<Working | null>(null);
  const [failure, setFailure] = useState<{ serial: string; detail: string } | null>(null);
  const [name, setName] = useState("");
  // Pairing by hand is the way when no Dock is looking, and the fallback when one is.
  const dockOnline = docks.some((d) => d.online);
  // A laptop or desktop is set up at its keyboard, so only phones and tablets get QR codes.
  const wantsQr = icon === "phone" || icon === "tablet";

  async function deviceIds(): Promise<Set<string> | null> {
    const res = await fetch("/api/admin/devices", { cache: "no-store" });
    if (!res.ok) return null;
    const { devices } = (await res.json()) as { devices: { id: string; userId: string }[] };
    return new Set(devices.filter((d) => d.userId === userId).map((d) => d.id));
  }

  // While the token is on screen, watch for the device that uses it: close the dialog and show the new device.
  useEffect(() => {
    if (!token || !before) return;
    let stopped = false;
    const timer = setInterval(async () => {
      if (Date.now() > token.expiresAt) return clearInterval(timer);
      const res = await fetch("/api/admin/devices", { cache: "no-store" }).catch(() => null);
      if (stopped || !res?.ok) return;
      const { devices } = (await res.json()) as { devices: { id: string; userId: string; name: string }[] };
      const added = devices.find((d) => d.userId === userId && !before.has(d.id));
      if (!added) return;
      clearInterval(timer);
      close();
      toast(`${added.name} paired.`);
      router.refresh();
    }, 2000);
    return () => { stopped = true; clearInterval(timer); };
    // `close` only resets state, so it is safe to leave out.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token, before, userId]);

  // The first time the Setup view is opened for a token, ask the Server for the setup wizard code.
  useEffect(() => {
    if (view !== "setup" || !token || setup) return;
    let stopped = false;
    void (async () => {
      const res = await fetch("/api/admin/setup-qr", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ pairingToken: token.pairingToken }) }).catch(() => null);
      const body = res ? ((await res.json().catch(() => ({}))) as { payload?: string; wifi?: boolean; error?: string }) : {};
      if (!stopped) setSetup(res?.ok && body.payload ? { payload: body.payload, wifi: !!body.wifi } : { error: body.error ?? "failed" });
    })();
    return () => { stopped = true; };
  }, [view, token, setup]);

  // While the dialog is open, keep the Docks and the tablets they see fresh.
  const loadDocks = useCallback(async () => {
    const res = await fetch("/api/admin/docks", { cache: "no-store" }).catch(() => null);
    if (res?.ok) setDocks(((await res.json()) as { docks: DockCard[] }).docks);
  }, []);
  useEffect(() => {
    if (!open) return;
    void loadDocks();
    const timer = setInterval(loadDocks, working ? 1500 : 2500);
    return () => clearInterval(timer);
  }, [open, working, loadDocks]);

  // Follow the install or pair the Dock was asked for, until it answers.
  useEffect(() => {
    if (!working) return;
    const { commandId, dockId, kind, serial } = working;
    let stopped = false;
    const timer = setInterval(async () => {
      const res = await fetch(`/api/admin/docks/${dockId}/commands`, { cache: "no-store" }).catch(() => null);
      if (stopped || !res?.ok) return;
      const { commands } = (await res.json()) as { commands: { id: string; status: string; detail: string | null }[] };
      const c = commands.find((x) => x.id === commandId);
      if (!c || c.status === "pending") return;
      clearInterval(timer);
      setWorking(null);
      if (c.status !== "done") return setFailure({ serial, detail: c.detail ?? (c.status === "expired" ? "The Dock did not pick it up in time." : "The Dock could not do it.") });
      if (kind === "install") return toast("Guard installed. Pair it next.");
      toast("Paired. The Guard is connecting.");
      close();
      router.refresh();
    }, 1500);
    return () => { stopped = true; clearInterval(timer); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [working]);

  function close() {
    setOpen(false);
    setBefore(null);
    setToken(null);
    setSetup(null);
    setView("pair");
    setError("");
    setStage("form");
    setWorking(null);
    setFailure(null);
  }

  /** Asks the Dock to install the Guard on, or pair, a tablet it found. */
  async function ask(kind: "install" | "pair", t: TabletCard) {
    setFailure(null);
    const res = await fetch(`/api/admin/docks/${t.dockId}/tablets/${encodeURIComponent(t.serial)}/${kind}`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: kind === "pair" ? JSON.stringify({ userId, deviceName: name, deviceIcon: icon }) : undefined,
    }).catch(() => null);
    if (res?.status === 202) return setWorking({ serial: t.serial, dockId: t.dockId, commandId: ((await res.json()) as { commandId: string }).commandId, kind });
    const body = res ? ((await res.json().catch(() => ({}))) as { error?: string }) : {};
    setFailure({ serial: t.serial, detail: body.error === "server_url_required" ? "Set the Server URL in Settings first."
      : body.error === "apk_missing" ? "This Server has no Guard APK to install."
      : body.error === "already_paired" ? "This tablet is already paired to a device."
      : body.error === "dock_offline" ? "The Dock is offline." : "Could not start that." });
  }

  /** The tablets that Docks see and that no device is paired with yet, for the list. */
  const unpaired = docks.filter((d) => d.online).flatMap((d) => d.tablets).filter((t) => t.known === null);

  /** The form's Next: with a Dock online a tablet is paired through it; otherwise (or by hand) a token is made. */
  function next(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const deviceName = String(new FormData(e.currentTarget).get("name")).trim();
    setName(deviceName);
    if (wantsQr && dockOnline) return setStage("dock");
    void issue(deviceName);
  }

  async function issue(deviceName: string) {
    setError("");
    setBusy(true);
    const known = await deviceIds().catch(() => null);
    const res = await fetch(`/api/admin/users/${userId}/pairing-tokens`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ deviceName, deviceIcon: icon }) });
    setBusy(false);
    if (res.ok) {
      setBefore(known ?? new Set());
      setToken(await res.json());
      setStage("token");
    } else setError("Could not make a pairing token.");
  }

  async function copy() {
    if (!token) return;
    toast(await copyText(token.pairingToken, tokenBox.current?.closest("dialog")) ? "Pairing token copied." : "Could not copy. Select the token and copy it by hand.");
  }

  return (
    <>
      <button className="secondary" onClick={() => setOpen(true)}><Icon name="plus" />Pair a device</button>
      <Modal open={open} title={stage === "token" && token ? "Pairing token" : "Pair a device"} onClose={close}>
        {stage === "dock" ? (
          <>
            <p className="waiting"><span className="loader" />Dock is looking for new devices.</p>
            <div className="devices">
              {unpaired.length === 0 && <p className="muted">Nothing new yet. Plug a tablet into the Dock's computer.</p>}
              {unpaired.map((t) => <UnpairedRow key={`${t.dockId}/${t.serial}`} tablet={t} working={working} failure={failure?.serial === t.serial ? failure.detail : undefined} onAsk={ask} onRefreshed={() => void loadDocks()} />)}
            </div>
            <div className="card-actions">
              <button type="button" className="link" onClick={close}>Cancel</button>
              <button type="button" className="secondary" disabled={busy || working !== null} onClick={() => void issue(name)}>{busy && <span className="loader" />}Pair manually</button>
            </div>
            {error && <p className="error" role="alert">{error}</p>}
          </>
        ) : stage === "token" && token ? (
          <>
            {!wantsQr ? null : serverUrl ? (
              <div className="qr-panel">
                <Segmented name="qr-view" label="QR code" value={view} onChange={setView} options={[{ value: "pair", label: "Pair" }, { value: "app", label: "Guard app" }, { value: "setup", label: "Setup" }]} />
                {view === "pair" && <QrCode text={pairingPayload(serverUrl, token.pairingToken, { servers: serverUrls, key: serverKey })} label="QR code that pairs the device" />}
                {view === "app" && <QrCode text={guardApkUrl(serverUrl)} label="QR code that downloads the Guard app" />}
                {view === "setup" && (setup === null ? <p className="waiting"><span className="loader" />Making the setup code.</p>
                  : "error" in setup ? <p className="qr-hint error" role="alert">{SETUP_ERRORS[setup.error] ?? "Could not make the setup code."}</p>
                  : <>
                      <QrCode plain text={setup.payload} label="QR code for the Android setup wizard" />
                      <p className="qr-hint">For a tablet that has just been factory reset: on the first screen tap the same spot six times, then scan this. It sets up the Guard and pairs it.{" "}
                        {setup.wifi ? "It joins the Wi-Fi saved in Settings." : <>No Wi-Fi is saved, so connect the tablet by hand when it asks. <Link href="/settings#setup-wifi">Save one in Settings</Link>.</>}</p>
                    </>)}
                {isLoopback(serverUrl) && <p className="qr-hint error">The Server URL only works on this machine. Tablets can't reach it.</p>}
              </div>
            ) : (
              <p className="muted">QR codes need a Server URL. <Link href="/settings">Set it in Settings</Link> first; the token below works on its own meanwhile.</p>
            )}
            <div className="token" ref={tokenBox}>
              <code>{token.pairingToken}</code>
              <small>One use. Expires <LocalTime ts={token.expiresAt} />. It will not be shown again.</small>
              <small className="waiting"><span className="loader" />Waiting for the device to pair. This closes when it does.</small>
            </div>
            <div className="card-actions">
              <button className="link" onClick={close}>Done</button>
              <button onClick={copy}><Icon name="copy" />Copy</button>
            </div>
          </>
        ) : (
          <form onSubmit={next}>
            <label className="field"><input name="name" placeholder=" " maxLength={100} required autoFocus autoComplete="off" /><span>Device name</span></label>
            <div className="device-kinds" role="radiogroup" aria-label="Device kind">
              {DEVICE_ICONS.map((k) => (
                <label key={k} className="device-kind">
                  <input type="radio" name="kind" value={k} checked={icon === k} onChange={() => setIcon(k)} />
                  <span><Icon name={k} />{ICON_LABELS[k]}</span>
                </label>
              ))}
            </div>
            {error && <p className="error" role="alert">{error}</p>}
            <div className="card-actions">
              <button type="button" className="link" onClick={close}>Cancel</button>
              <button disabled={busy}>{busy && <span className="loader" />}{wantsQr && dockOnline ? "Next" : "Make token"}</button>
            </div>
          </form>
        )}
      </Modal>
    </>
  );
}

/** A tablet the Dock found that no device is paired with: install the Guard on it, or pair it once the Guard is there. */
function UnpairedRow({ tablet: t, working, failure, onAsk, onRefreshed }: { tablet: TabletCard; working: Working | null; failure?: string; onAsk: (kind: "install" | "pair", t: TabletCard) => void; onRefreshed: () => void }) {
  const mine = working?.serial === t.serial;
  const meta = [t.androidVersion ? `Android ${t.androidVersion}` : undefined, t.batteryPercent !== null ? `${t.batteryPercent}%${t.charging ? " charging" : ""}` : undefined].filter(Boolean).join(" · ");
  const action = t.need === "new" ? "install" : t.need === "set_up" ? "pair" : null;
  const text = mine || t.need === "busy" ? (t.busy ?? "Working...") : t.need === "set_up" ? "The Guard is installed. Ready to pair." : t.need === "new" ? "The Guard is not installed." : needText(t.need, t.accountTypes);
  return (
    <DeviceTile
      icon="phone"
      name={tabletName(t)}
      meta={meta}
      notes={<><span className="meta">{text}</span>{failure && <span className="meta error" role="alert">{failure}</span>}</>}
      chips={(mine || t.need === "busy") ? <span className="chip info"><span className="loader" />{mine && working?.kind === "pair" ? "Pairing" : "Working"}</span> : undefined}
      actions={
        <>
          <RefreshTabletButton dockId={t.dockId} name={tabletName(t)} onDone={onRefreshed} />
          {action && !mine && t.need !== "busy" && <button disabled={working !== null} onClick={() => onAsk(action, t)}>{action === "install" ? "Install Guard" : "Pair"}</button>}
        </>
      }
    />
  );
}
