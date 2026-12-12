"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { useToast } from "@/app/toast";

/** The time zone the Server reads times of day in: docking deadlines and the nightly token rotation. It has to match the tablets' zone. */
export function TimeZoneSettings({ saved }: { saved: string }) {
  const router = useRouter();
  const toast = useToast();
  const [value, setValue] = useState(saved);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const browser = typeof Intl !== "undefined" ? Intl.DateTimeFormat().resolvedOptions().timeZone : saved;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    const res = await fetch("/api/admin/settings/time-zone", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ timeZone: value.trim() }) });
    setBusy(false);
    if (!res.ok) return setMessage("That is not a time zone name. Use one like Europe/London.");
    setMessage("");
    toast("Time zone saved.");
    router.refresh();
  }

  return (
    <form className="card" onSubmit={submit}>
      <div className="setting">
        <div>
          <strong>Time zone</strong>
          <small>Docking deadlines and the nightly token rotation are times of day. The Server runs in its own zone, so tell it yours. It should match the devices' zone.</small>
        </div>
      </div>
      <label className="field">
        <input value={value} onChange={(e) => { setValue(e.target.value); setMessage(""); }} placeholder=" " autoComplete="off" spellCheck={false} />
        <span>Time zone</span>
      </label>
      {message && <small className="error" role="alert">{message}</small>}
      <div className="card-actions">
        <span className="grow" />
        <button type="submit" disabled={busy || value.trim() === saved}>Save</button>
        {browser !== value.trim() && <button type="button" className="secondary" onClick={() => { setValue(browser); setMessage(""); }}>Use this browser's ({browser})</button>}
      </div>
    </form>
  );
}
