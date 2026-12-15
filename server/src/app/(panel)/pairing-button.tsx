"use client";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { Modal } from "@/app/confirm-dialog";
import { Segmented } from "@/app/controls";
import { DockLink } from "@/app/dock-link";
import { Icon } from "@/app/icons";
import { QrCode } from "@/app/qr-code";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { useViewSlide } from "@/app/view-slide";
import { copyText } from "@/lib/clipboard";
import { needText } from "@/lib/dock-need";
import type { TabletCard } from "@/lib/dock-tablets";
import type { DockCard } from "@/lib/panel";
import { tabletName } from "./docks-ui";
import { DeviceTile } from "./device-tile";
import { RefreshTabletButton } from "./refresh-tablet-button";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";
import { guardApkUrl, isLoopback, pairingPayload } from "@/lib/server-url";
import { JumpLink, ReturnHere, useReopen } from "@/app/jump";

type Stage = "form" | "pair";
type View = "dock" | "app" | "setup";
type Working = { serial: string; dockId: string; commandId: string; kind: "install" | "pair" };

const SETUP_ERRORS: Record<string, string> = {
  server_url_required: "The setup code needs a Server URL.",
  server_url_loopback: "The Server URL only works on this machine, so a device could not download the Guard from it.",
  apk_missing: "This Server has no signed Guard APK to hand out.",
};
/** The setup errors that the Server URL setting puts right. */
const SERVER_URL_ERRORS = ["server_url_required", "server_url_loopback"];

const ICON_LABELS: Record<DeviceIcon, string> = { phone: "Phone", tablet: "Tablet", laptop: "Laptop", desktop: "Desktop" };

/**
 * Asks for the device's name and kind, then offers the three ways to pair it: through a Dock, with the Guard app, or in the factory
 * reset setup wizard. A one-time pairing token is made when a way that needs it is shown; it is never stored in plain text.
 */
export function PairingButton({ userId, serverUrl, serverUrls, serverKey }: { userId: string; serverUrl?: string; serverUrls?: string[]; serverKey?: string }) {
  const toast = useToast();
  const router = useRouter();
  const tokenBox = useRef<HTMLDivElement>(null);
  // Which opening of the dialog this is, so that an answer that comes after it was closed is dropped.
  const session = useRef(0);
  const issuing = useRef(false);
  // The devices this User had when the token was made. A device that shows up after that is the one that paired.
  const [before, setBefore] = useState<Set<string> | null>(null);
  const [open, setOpen] = useState(false);
  const [icon, setIcon] = useState<DeviceIcon>("phone");
  // Until a name is typed, the device is called after its kind.
  const [typedName, setTypedName] = useState<string | null>(null);
  const name = typedName ?? ICON_LABELS[icon];
  const [token, setToken] = useState<{ pairingToken: string; expiresAt: number } | null>(null);
  const [error, setError] = useState("");
  const [view, setView] = useState<View>("dock");
  const slide = useViewSlide<HTMLDivElement>(view, ["dock", "app", "setup"]);
  // The setup wizard code is made on request, because it carries the Wi-Fi password.
  const [setup, setSetup] = useState<{ payload: string; wifi: boolean } | { error: string } | null>(null);
  const [stage, setStage] = useState<Stage>("form");
  const [docks, setDocks] = useState<DockCard[] | null>(null);
  const [working, setWorking] = useState<Working | null>(null);
  const [failure, setFailure] = useState<{ serial: string; detail: string } | null>(null);
  // A laptop or desktop is set up at its keyboard, so only phones and tablets get the three ways.
  const wantsQr = icon === "phone" || icon === "tablet";
  const dockOnline = docks?.some((d) => d.online) ?? false;

  // Return, after a jump out of this dialog: open it again where it was.
  useReopen(`pair:${userId}`, (was) => {
    setIcon(was.icon as DeviceIcon);
    setTypedName(was.name || null);
    setView(was.view as View);
    setStage(was.stage as Stage);
    setOpen(true);
  });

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

  // The first time the Factory setup tab is shown for a token, ask the Server for the setup wizard code.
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

  // Make the token when something that needs it is first on screen.
  useEffect(() => {
    if (stage !== "pair" || (wantsQr && view === "dock") || token || error) return;
    void issue();
    // `issue` reads only what is listed here and what cannot change while the dialog is on this stage.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stage, view, token, error, wantsQr]);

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
    session.current++;
    issuing.current = false;
    setOpen(false);
    setBefore(null);
    setToken(null);
    setSetup(null);
    setView("dock");
    setError("");
    setStage("form");
    setWorking(null);
    setFailure(null);
    setTypedName(null);
  }

  /** Asks the Dock to install the Guard on, or pair, a tablet it found. */
  async function ask(kind: "install" | "pair", t: TabletCard) {
    setFailure(null);
    const res = await fetch(`/api/admin/docks/${t.dockId}/tablets/${encodeURIComponent(t.serial)}/${kind}`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: kind === "pair" ? JSON.stringify({ userId, deviceName: name.trim(), deviceIcon: icon }) : undefined,
    }).catch(() => null);
    if (res?.status === 202) return setWorking({ serial: t.serial, dockId: t.dockId, commandId: ((await res.json()) as { commandId: string }).commandId, kind });
    const body = res ? ((await res.json().catch(() => ({}))) as { error?: string }) : {};
    setFailure({ serial: t.serial, detail: body.error === "server_url_required" ? "Set the Server URL in Settings first."
      : body.error === "apk_missing" ? "This Server has no Guard APK to install."
      : body.error === "already_paired" ? "This device is already paired to a device."
      : body.error === "dock_offline" ? "The Dock is offline." : "Could not start that." });
  }

  /** The tablets that Docks see and that no device is paired with yet, for the list. */
  const unpaired = (docks ?? []).filter((d) => d.online).flatMap((d) => d.tablets).filter((t) => t.known === null);

  function next(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (name.trim()) setStage("pair");
  }

  async function issue() {
    if (issuing.current) return;
    issuing.current = true;
    const mine = session.current;
    const known = await deviceIds().catch(() => null);
    const res = await fetch(`/api/admin/users/${userId}/pairing-tokens`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ deviceName: name.trim(), deviceIcon: icon }) }).catch(() => null);
    const made = res?.ok ? ((await res.json()) as { pairingToken: string; expiresAt: number }) : null;
    if (mine !== session.current) return;
    issuing.current = false;
    if (!made) return setError("Could not make a pairing token.");
    setBefore(known ?? new Set());
    setToken(made);
  }

  async function copy() {
    if (!token) return;
    toast(await copyText(token.pairingToken, tokenBox.current?.closest("dialog")) ? "Pairing token copied." : "Could not copy. Select the token and copy it by hand.");
  }

  const waiting = <small className="waiting"><span className="loader" />Waiting for the device to pair. This closes when it does.</small>;
  const tokenMissing = error
    ? <div className="pair-empty"><p className="error" role="alert">{error}</p><button type="button" className="secondary" onClick={() => setError("")}>Try again</button></div>
    : <p className="waiting"><span className="loader" />Making a pairing token.</p>;
  const tokenText = token && (
    <div className="token" ref={tokenBox}>
      <code>{token.pairingToken}</code>
      <small>One use. Expires <LocalTime ts={token.expiresAt} />. It will not be shown again.</small>
      {waiting}
    </div>
  );
  // A device paired here has not been through a Dock, which alone can grant some things. A Dock that sees it later does (lib/dock-tune.ts).
  const dockLater = <>time limits, usage history and screenshots don't work, the display is not set, and battery saving may stop the Guard. Plug it into a <DockLink onClick={close} /> once (tap Allow if it asks) and that fixes itself.</>;
  const noServerUrl = <p className="muted">QR codes need a Server URL. <JumpLink href="/settings#server-url" onClick={close}>Set it in Settings</JumpLink> first.</p>;
  const loopback = serverUrl && isLoopback(serverUrl) && <p className="qr-hint error">The Server URL only works on this machine. Devices can't reach it.</p>;

  return (
    <>
      <button className="secondary" onClick={() => setOpen(true)}><Icon name="plus" />Pair a device</button>
      <Modal open={open} title={stage === "pair" ? `Pair ${name.trim()}` : "Pair a device"} onClose={close} wide={stage === "pair" && wantsQr}>
        {/* A jump from in here comes back to the same step. */}
        <ReturnHere value={{ key: `pair:${userId}`, label: "pairing", data: { icon, name: typedName ?? "", view, stage } }}>
        {stage === "form" ? (
          <form onSubmit={next}>
            <label className="field"><input name="name" placeholder=" " maxLength={100} required autoFocus autoComplete="off" value={name} onChange={(e) => setTypedName(e.target.value)} onFocus={(e) => e.target.select()} /><span>Device name</span></label>
            <div className="device-kinds" role="radiogroup" aria-label="Device kind">
              {DEVICE_ICONS.map((k) => (
                <label key={k} className="device-kind">
                  <input type="radio" name="kind" value={k} checked={icon === k} onChange={() => setIcon(k)} />
                  <span><Icon name={k} />{ICON_LABELS[k]}</span>
                </label>
              ))}
            </div>
            <div className="card-actions">
              <button type="button" className="link" onClick={close}>Cancel</button>
              <button>Next</button>
            </div>
          </form>
        ) : (
          <>
            {wantsQr && (
              <div className="pair-tabs">
                <Segmented name="pair-view" label="How to pair" value={view} onChange={setView} options={[{ value: "dock", label: "Dock" }, { value: "app", label: "Guard app" }, { value: "setup", label: "Factory setup" }]} />
              </div>
            )}
            <div className="view" ref={slide}>
              {!wantsQr ? (tokenText || tokenMissing) : view === "dock" ? (
                <>
                  {docks === null ? <p className="waiting"><span className="loader" />Looking for your Dock.</p>
                    : docks.length === 0 ? (
                      <div className="pair-empty">
                        <strong>No Dock yet</strong>
                        <p className="muted">A <DockLink onClick={close} /> is a computer you plug devices into with a USB cable. It installs the Guard and pairs them for you.</p>
                        {!serverUrl && <p className="muted">It needs a Server URL. <JumpLink href="/settings#server-url" onClick={close}>Set it in Settings</JumpLink> first.</p>}
                      </div>
                    ) : !dockOnline ? (
                      <div className="pair-empty">
                        <strong>Your Dock is offline</strong>
                        <p className="muted">Start the computer it runs on. This updates by itself when the Dock is back.</p>
                      </div>
                    ) : (
                      <>
                        <p className="waiting"><span className="loader" />Dock is looking for new devices.</p>
                        <div className="devices">
                          {unpaired.length === 0 && <p className="muted">Nothing new yet. Plug a device into the Dock's computer.</p>}
                          {unpaired.map((t) => <UnpairedRow key={`${t.dockId}/${t.serial}`} tablet={t} working={working} failure={failure?.serial === t.serial ? failure.detail : undefined} onAsk={ask} onRefreshed={() => void loadDocks()} />)}
                        </div>
                      </>
                    )}
                  {docks !== null && !dockOnline && (
                    <div className="pair-add-dock">
                      <JumpLink href="/settings#docks" className={docks.length ? "secondary" : "btn"} onClick={close}>{docks.length ? "See your Docks" : <><Icon name="plus" />Add a Dock</>}</JumpLink>
                    </div>
                  )}
                </>
              ) : !serverUrl ? (
                <>
                  {noServerUrl}
                  {view === "app" && (tokenText || tokenMissing)}
                </>
              ) : !token ? tokenMissing : view === "app" ? (
                <>
                  <p className="pair-note"><strong>Only for a device where the Guard is already set up.</strong> A new one needs a <DockLink onClick={close} /> or Factory setup. If it has never been on a Dock, {dockLater}</p>
                  <div className="qr-pair">
                    <figure className="qr-step">
                      <figcaption><strong>1. Get the Guard app</strong><small>Scan with the camera and install it.</small></figcaption>
                      <QrCode text={guardApkUrl(serverUrl)} label="QR code that downloads the Guard app" />
                    </figure>
                    <figure className="qr-step">
                      <figcaption><strong>2. Pair it</strong><small>Open Guard and scan this.</small></figcaption>
                      <QrCode text={pairingPayload(serverUrl, token.pairingToken, { servers: serverUrls, key: serverKey })} label="QR code that pairs the device" />
                    </figure>
                  </div>
                  {loopback}
                  <p className="muted">No camera? Type this token into the Guard.</p>
                  {tokenText}
                </>
              ) : (
                <>
                  <p className="pair-note">Until the device has been on a Dock, {dockLater}</p>
                  <div className="qr-panel">
                    {setup === null ? <p className="waiting"><span className="loader" />Making the setup code.</p>
                      : "error" in setup ? <p className="qr-hint error" role="alert">{SETUP_ERRORS[setup.error] ?? "Could not make the setup code."}{SERVER_URL_ERRORS.includes(setup.error) && <> <JumpLink href="/settings#server-url" onClick={close}>Change it in Settings</JumpLink>.</>}</p>
                      : <>
                          <QrCode plain text={setup.payload} label="QR code for the Android setup wizard" />
                          <p className="qr-hint">For a device that has just been factory reset: on the first screen tap the same spot six times, then scan this. It sets up the Guard and pairs it.{" "}
                            {setup.wifi ? "It joins your saved Wi-Fi." : "No Wi-Fi is saved, so connect the device by hand when it asks."}</p>
                          <JumpLink href="/settings#setup-wifi" className="secondary" onClick={close}>{setup.wifi ? "Change Wi-Fi" : "Add Wi-Fi"}</JumpLink>
                        </>}
                    {/* Not said twice when it is why there is no code. */}
                    {!(setup && "error" in setup) && loopback}
                  </div>
                  {waiting}
                </>
              )}
            </div>
            <div className="card-actions">
              <button type="button" className="link" onClick={close}>{token ? "Done" : "Cancel"}</button>
              {token && (!wantsQr || view === "app") && <button type="button" onClick={copy}><Icon name="copy" />Copy token</button>}
            </div>
          </>
        )}
        </ReturnHere>
      </Modal>
    </>
  );
}

/** A tablet the Dock found that no device is paired with: install the Guard on it, or pair it once the Guard is there. */
function UnpairedRow({ tablet: t, working, failure, onAsk, onRefreshed }: { tablet: TabletCard; working: Working | null; failure?: string; onAsk: (kind: "install" | "pair", t: TabletCard) => void; onRefreshed: () => void }) {
  const mine = working?.serial === t.serial;
  const meta = [t.androidVersion ? `Android ${t.androidVersion}` : undefined, t.batteryPercent !== null ? `${t.batteryPercent}%${t.charging ? " charging" : ""}` : undefined].filter(Boolean).join(" · ");
  const action = t.need === "new" ? "install" : t.need === "set_up" ? "pair" : null;
  const text = mine || t.need === "busy" ? (t.busy ?? "Working...") : t.need === "set_up" ? "The Guard is installed. Ready to pair." : t.need === "new" ? "The Guard is not installed." : t.need === "adb_blocked" && t.notice !== null ? t.notice : needText(t.need, t.accountTypes);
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
