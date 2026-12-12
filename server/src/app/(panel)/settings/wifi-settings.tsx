"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Segmented, SwitchRow } from "@/app/controls";
import { useToast } from "@/app/toast";
import type { WifiSecurity, WifiState } from "@/lib/setup-wifi";

/** What the password field shows when one is saved and nothing is being typed. A fixed number of dots, so its length is not given away. */
const DOTS = "•".repeat(10);

const PROBLEMS: Record<string, string> = {
  ssid_too_long: "A Wi-Fi name is at most 32 bytes long.",
  password_required: "This kind of network needs a password.",
  password_too_short: "That password is too short for this kind of network. WPA needs at least 8 characters.",
  password_too_long: "That password is too long. WPA takes at most 63 characters.",
};

/**
 * The Wi-Fi the setup wizard QR code joins before it downloads the Guard. Optional: without it the wizard asks for a
 * network by hand. The password is part of the QR code, so it is kept as it is (like the Quick sign in password) and
 * never shown again after saving. The pairing dialog's Factory setup tab opens this in a dialog of its own, with [onClose].
 */
export function WifiSettings({ saved, onClose, onSaved }: { saved: WifiState; onClose?: () => void; onSaved?: () => void }) {
  const router = useRouter();
  const toast = useToast();
  const [ssid, setSsid] = useState(saved.ssid ?? "");
  const [security, setSecurity] = useState<WifiSecurity>(saved.security);
  const [hidden, setHidden] = useState(saved.hidden);
  const [password, setPassword] = useState("");
  const [focused, setFocused] = useState(false);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const has = saved.ssid !== null;
  const changed = ssid.trim() !== (saved.ssid ?? "") || security !== saved.security || hidden !== saved.hidden || password !== "";

  async function submit(e: FormEvent) {
    e.preventDefault();
    const name = ssid.trim();
    if (!name) return setMessage("Enter the network's name.");
    setBusy(true);
    const body: { ssid?: string; password?: string; security?: WifiSecurity; hidden?: boolean } = {};
    if (name !== (saved.ssid ?? "")) body.ssid = name;
    if (security !== saved.security) body.security = security;
    if (hidden !== saved.hidden) body.hidden = hidden;
    if (password !== "" && security !== "NONE") body.password = password;
    if (!has) Object.assign(body, { ssid: name, security }); // A first save sends the whole network.
    const res = await fetch("/api/admin/settings/wifi", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).catch(() => null);
    setBusy(false);
    if (!res?.ok) {
      const { error } = res ? ((await res.json().catch(() => ({}))) as { error?: string }) : {};
      return setMessage((error && PROBLEMS[error]) ?? "Could not save.");
    }
    setPassword("");
    setMessage("");
    toast("Wi-Fi saved.");
    router.refresh();
    onSaved?.();
  }

  async function clear() {
    setBusy(true);
    const res = await fetch("/api/admin/settings/wifi", { method: "DELETE" }).catch(() => null);
    setBusy(false);
    if (!res?.ok) return setMessage("Could not clear it.");
    setSsid("");
    setPassword("");
    setSecurity("WPA");
    setHidden(false);
    setMessage("");
    toast("Wi-Fi cleared.");
    router.refresh();
  }

  return (
    <form className="card" id="setup-wifi" onSubmit={submit}>
      <div className="setting">
        <div>
          <strong>Setup Wi-Fi</strong>
          <small>The network a factory reset device joins when you scan the Factory setup QR code in the pairing dialog, so it can download the Guard. Optional: without it the device asks for a network by hand. The password goes into the QR code, so only show that code to people you would give the password to.</small>
        </div>
      </div>
      <label className="field">
        <input value={ssid} onChange={(e) => { setSsid(e.target.value); setMessage(""); }} placeholder=" " autoComplete="off" spellCheck={false} autoCapitalize="none" maxLength={64} />
        <span>Network name</span>
      </label>
      <Segmented name="wifi-security" label="Security" value={security} onChange={(v) => { setSecurity(v); setMessage(""); }} options={[{ value: "WPA", label: "WPA / WPA2 / WPA3" }, { value: "WEP", label: "WEP" }, { value: "NONE", label: "Open" }]} />
      {security !== "NONE" && (
        <label className="field">
          <input
            type="password"
            value={saved.passwordSet && !focused && password === "" ? DOTS : password}
            onChange={(e) => { setPassword(e.target.value); setMessage(""); }}
            onFocus={() => setFocused(true)}
            onBlur={() => setFocused(false)}
            placeholder=" "
            autoComplete="new-password"
            spellCheck={false}
          />
          <span>Password</span>
        </label>
      )}
      <SwitchRow label="Hidden network" hint="Turn on if the network does not broadcast its name." checked={hidden} disabled={busy} onChange={setHidden} />
      <small className="muted">
        {has ? `${saved.ssid} is saved. ${security === "NONE" ? "" : saved.passwordSet ? "The password is saved and not shown again: tap the dots to type a new one." : "No password is saved."}` : "Nothing is saved."}
      </small>
      {message && <small className="error" role="alert">{message}</small>}
      <div className="card-actions">
        {onClose && <button type="button" className="link" onClick={onClose}>Cancel</button>}
        <span className="grow" />
        {has && <button type="button" className="secondary" disabled={busy} onClick={clear}>Clear</button>}
        <button type="submit" disabled={busy || !changed}>{busy && <span className="loader" />}Save</button>
      </div>
    </form>
  );
}
