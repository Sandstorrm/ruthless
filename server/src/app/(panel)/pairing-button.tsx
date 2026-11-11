"use client";
import { useState, type FormEvent } from "react";
import { Modal } from "@/app/confirm-dialog";
import { Icon } from "@/app/icons";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { DEVICE_ICONS, type DeviceIcon } from "@/lib/device-icons";

const ICON_LABELS: Record<DeviceIcon, string> = { phone: "Phone", tablet: "Tablet", laptop: "Laptop", desktop: "Desktop" };

/** Asks for the device's name and kind, then issues a one-time pairing token. The token is shown once and never stored in plain text. */
export function PairingButton({ userId }: { userId: string }) {
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [icon, setIcon] = useState<DeviceIcon>("tablet");
  const [token, setToken] = useState<{ pairingToken: string; expiresAt: number } | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  function close() {
    setOpen(false);
    setToken(null);
    setError("");
  }

  async function issue(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError("");
    setBusy(true);
    const deviceName = String(new FormData(e.currentTarget).get("name")).trim();
    const res = await fetch(`/api/admin/users/${userId}/pairing-tokens`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ deviceName, deviceIcon: icon }) });
    setBusy(false);
    if (res.ok) setToken(await res.json());
    else setError("Could not make a pairing token.");
  }

  async function copy() {
    if (!token) return;
    try {
      await navigator.clipboard.writeText(token.pairingToken);
      toast("Pairing token copied.");
    } catch {
      toast("Could not copy. Select the token and copy it by hand.");
    }
  }

  return (
    <>
      <button className="secondary" onClick={() => setOpen(true)}><Icon name="plus" />Pair a device</button>
      <Modal open={open} title={token ? "Pairing token" : "Pair a device"} onClose={close}>
        {token ? (
          <>
            <div className="token">
              <code>{token.pairingToken}</code>
              <small>One use. Expires <LocalTime ts={token.expiresAt} />. Enter it on the device; it will not be shown again.</small>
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
