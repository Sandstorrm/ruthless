"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { useToast } from "@/app/toast";

/**
 * Quick sign in: one email and password for every tablet, such as a shared family Google account for the Play Store.
 * They are typed into a tablet by the Dock ("Type email" and "Type password" in the device's Live menu). The email is shown
 * and can be edited; the password is never shown again after saving, the panel only learns whether one is saved.
 */
export function QuickSignInSettings({ email: savedEmail, passwordSet }: { email: string | null; passwordSet: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [email, setEmail] = useState(savedEmail ?? "");
  const [password, setPassword] = useState("");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const saved = savedEmail !== null || passwordSet;
  const changed = (email !== (savedEmail ?? "") && email !== "") || password !== "";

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
      <div className="setting">
        <div>
          <strong>Quick sign in</strong>
          <small>
            An email and password for every device, so you can sign a tablet in without typing on it. It can be a family account: one Google account shared by the
            tablets, for the Play Store. On a tablet in a Dock, tap into the field, then open the device&apos;s Live menu and press Type email or Type password and the Dock types it
            over ADB, so it never touches the clipboard. {saved ? `${savedEmail ? "The email is saved. " : ""}${passwordSet ? "The password is saved and not shown again." : "No password is saved."}` : "Nothing is saved."}
          </small>
        </div>
        <span className={saved ? "chip ok" : "chip"}>{saved ? "Saved" : "Not saved"}</span>
      </div>
      <label className="field">
        <input type="email" value={email} onChange={(e) => { setEmail(e.target.value); setMessage(""); }} placeholder=" " autoComplete="off" spellCheck={false} autoCapitalize="none" />
        <span>Email</span>
      </label>
      <label className="field">
        <input type="password" value={password} onChange={(e) => { setPassword(e.target.value); setMessage(""); }} placeholder=" " autoComplete="new-password" spellCheck={false} />
        <span>{passwordSet ? "New password (leave empty to keep it)" : "Password"}</span>
      </label>
      {message && <small className="error" role="alert">{message}</small>}
      <div className="card-actions">
        <span className="grow" />
        {saved && <button type="button" className="secondary" disabled={busy} onClick={clear}>Clear</button>}
        <button type="submit" disabled={busy || !changed}>Save</button>
      </div>
    </form>
  );
}
