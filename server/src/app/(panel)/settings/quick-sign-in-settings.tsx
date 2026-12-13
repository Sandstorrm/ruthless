"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { SwitchRow } from "@/app/controls";
import { DockLink } from "@/app/dock-link";
import { useToast } from "@/app/toast";

/** What the password field shows when one is saved and nothing is being typed. A fixed number of dots, so its length is not given away. */
const DOTS = "•".repeat(10);

/**
 * Quick sign in: one email and password for every tablet, such as a shared family Google account for the Play Store.
 * Off until it is switched on. They are typed into a tablet by the Dock ("Type email" and "Type password" in the device's Live menu).
 * The email is shown and can be edited; the password is never shown again after saving (the field shows dots when one is saved).
 * `id="quick-sign-in"` is what the Live dialog's Sign in button links to.
 */
export function QuickSignInSettings({ enabled: savedEnabled, email: savedEmail, passwordSet }: { enabled: boolean; email: string | null; passwordSet: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [enabled, setEnabled] = useState(savedEnabled);
  const [email, setEmail] = useState(savedEmail ?? "");
  const [password, setPassword] = useState("");
  const [focused, setFocused] = useState(false);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const saved = savedEmail !== null || passwordSet;
  const changed = (email !== (savedEmail ?? "") && email !== "") || password !== "";

  async function toggle(next: boolean) {
    setEnabled(next);
    setBusy(true);
    const res = await fetch("/api/admin/settings/quick-sign-in", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ enabled: next }) }).catch(() => null);
    setBusy(false);
    if (!res?.ok) {
      setEnabled(!next);
      return toast("Could not save.");
    }
    toast(next ? "Quick sign in is on." : "Quick sign in is off.");
    router.refresh();
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    const body: { email?: string; password?: string } = {};
    if (email !== (savedEmail ?? "") && email !== "") body.email = email.trim();
    if (password !== "") body.password = password;
    const res = await fetch("/api/admin/settings/quick-sign-in", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    setBusy(false);
    if (!res.ok) {
      const { error } = (await res.json().catch(() => ({}))) as { error?: string };
      return setMessage(error === "untypeable_email" ? "The Dock can only type an email of letters, digits and symbols from a US keyboard, with no spaces. Max 254 characters."
        : error === "untypeable_password" ? "The Dock can only type letters, digits, spaces and the symbols on a US keyboard. Max 128 characters."
        : "Could not save.");
    }
    setPassword("");
    setMessage("");
    toast("Quick sign in saved.");
    router.refresh();
  }

  async function clear() {
    setBusy(true);
    const res = await fetch("/api/admin/settings/quick-sign-in", { method: "DELETE" });
    setBusy(false);
    if (!res.ok) return setMessage("Could not clear it.");
    setEmail("");
    setPassword("");
    toast("Quick sign in cleared.");
    router.refresh();
  }

  return (
    <form className="card" onSubmit={submit}>
      <SwitchRow
        id="quick-sign-in"
        label="Quick sign in"
        hint={<><DockLink>Needs a Dock.</DockLink> One email and password for every device, so you can sign a device in without typing on it. It can be a family account: one Google account shared by the devices, for the Play Store. With a device in a <DockLink />, tap into the field on it, then open the device's Live menu and press Type email or Type password. The Dock types it over ADB, so it never touches the clipboard.</>}
        checked={enabled}
        disabled={busy}
        onChange={toggle}
      />
      {enabled && (
        <>
          <label className="field">
            <input type="email" value={email} onChange={(e) => { setEmail(e.target.value); setMessage(""); }} placeholder=" " autoComplete="off" spellCheck={false} autoCapitalize="none" />
            <span>Email</span>
          </label>
          <label className="field">
            <input
              type="password"
              value={passwordSet && !focused && password === "" ? DOTS : password}
              onChange={(e) => { setPassword(e.target.value); setMessage(""); }}
              onFocus={() => setFocused(true)}
              onBlur={() => setFocused(false)}
              placeholder=" "
              autoComplete="new-password"
              spellCheck={false}
            />
            <span>Password</span>
          </label>
          <small className="muted">
            {saved ? `${savedEmail ? "The email is saved. " : ""}${passwordSet ? "The password is saved and not shown again: tap the dots to type a new one." : "No password is saved."}` : "Nothing is saved."}
          </small>
          {message && <small className="error" role="alert">{message}</small>}
          <div className="card-actions">
            <span className="grow" />
            {saved && <button type="button" className="secondary" disabled={busy} onClick={clear}>Clear</button>}
            <button type="submit" disabled={busy || !changed}>Save</button>
          </div>
        </>
      )}
    </form>
  );
}
