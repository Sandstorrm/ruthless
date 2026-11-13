"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { useToast } from "@/app/toast";

/**
 * The shared family Google account's password, kept so the Dock can type it into a tablet (a "Type password" button on the
 * device's row). It is never shown again after saving: the panel only learns whether one is saved.
 */
export function FamilyPasswordSettings({ saved }: { saved: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [value, setValue] = useState("");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    const res = await fetch("/api/admin/settings/family-password", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ password: value }) });
    setBusy(false);
    if (!res.ok) return setMessage(res.status === 400 ? "The Dock can only type letters, digits, spaces and the symbols on a US keyboard. Max 128 characters." : "Could not save the password.");
    setValue("");
    setMessage("");
    toast("Family account password saved.");
    router.refresh();
  }

  async function clear() {
    setBusy(true);
    const res = await fetch("/api/admin/settings/family-password", { method: "DELETE" });
    setBusy(false);
    if (!res.ok) return setMessage("Could not clear the password.");
    toast("Family account password cleared.");
    router.refresh();
  }

  return (
    <form className="card" onSubmit={submit}>
      <div className="setting">
        <div>
          <strong>Family account password</strong>
          <small>
            The password of the shared Google account for the Play Store. On a tablet in a Dock, tap into the password field, then press Type password on the
            device's row and the Dock types it over ADB, so it never touches the clipboard. {saved ? "A password is saved. It is not shown again." : "None is saved."}
          </small>
        </div>
        <span className={saved ? "chip ok" : "chip"}>{saved ? "Saved" : "Not saved"}</span>
      </div>
      <label className="field">
        <input type="password" value={value} onChange={(e) => { setValue(e.target.value); setMessage(""); }} placeholder=" " autoComplete="new-password" spellCheck={false} />
        <span>{saved ? "New password" : "Password"}</span>
      </label>
      {message && <small className="error" role="alert">{message}</small>}
      <div className="card-actions">
        <span className="grow" />
        {saved && <button type="button" className="secondary" disabled={busy} onClick={clear}>Clear</button>}
        <button type="submit" disabled={busy || value === ""}>Save</button>
      </div>
    </form>
  );
}
