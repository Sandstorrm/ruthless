"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { Modal } from "@/app/confirm-dialog";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { QrCode } from "@/app/qr-code";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { copyText } from "@/lib/clipboard";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";
import { guardApkUrl, isLoopback, pairingPayload } from "@/lib/server-url";

const ICON_LABELS: Record<DeviceIcon, string> = { phone: "Phone", tablet: "Tablet", laptop: "Laptop", desktop: "Desktop" };

/** Asks for the device's name and kind, then issues a one-time pairing token. The token is shown once and never stored in plain text. */
export function PairingButton({ userId, serverUrl }: { userId: string; serverUrl?: string }) {
  const toast = useToast();
  const router = useRouter();
  const tokenBox = useRef<HTMLDivElement>(null);
  // The devices this User had when the token was made. A device that shows up after that is the one that paired.
  const [before, setBefore] = useState<Set<string> | null>(null);
  const [open, setOpen] = useState(false);
  const [icon, setIcon] = useState<DeviceIcon>("tablet");
  const [token, setToken] = useState<{ pairingToken: string; expiresAt: number } | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [view, setView] = useState<"pair" | "app">("pair");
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

  function close() {
    setOpen(false);
    setBefore(null);
    setToken(null);
    setView("pair");
    setError("");
  }

  async function issue(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError("");
    setBusy(true);
    const deviceName = String(new FormData(e.currentTarget).get("name")).trim();
    const known = await deviceIds().catch(() => null);
    const res = await fetch(`/api/admin/users/${userId}/pairing-tokens`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ deviceName, deviceIcon: icon }) });
    setBusy(false);
    if (res.ok) {
      setBefore(known ?? new Set());
      setToken(await res.json());
    } else setError("Could not make a pairing token.");
  }

  async function copy() {
    if (!token) return;
    toast(await copyText(token.pairingToken, tokenBox.current?.closest("dialog")) ? "Pairing token copied." : "Could not copy. Select the token and copy it by hand.");
  }

  return (
    <>
      <button className="secondary" onClick={() => setOpen(true)}><Icon name="plus" />Pair a device</button>
      <Modal open={open} title={token ? "Pairing token" : "Pair a device"} onClose={close}>
        {token ? (
          <>
            {!wantsQr ? null : serverUrl ? (
              <div className="qr-panel">
                <Segmented name="qr-view" label="QR code" value={view} onChange={setView} options={[{ value: "pair", label: "Pair" }, { value: "app", label: "Guard app" }]} />
                {view === "pair"
                  ? <QrCode text={pairingPayload(serverUrl, token.pairingToken)} label="QR code that pairs the device" />
                  : <QrCode text={guardApkUrl(serverUrl)} label="QR code that downloads the Guard app" />}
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
          <form onSubmit={issue}>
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
              <button disabled={busy}>{busy && <span className="loader" />}Make token</button>
            </div>
          </form>
        )}
      </Modal>
    </>
  );
}
