"use client";
import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { useToast } from "@/app/toast";
import { isLoopback, parseServerUrl } from "@/lib/server-url";

/** The address Guards reach the Server at. Pairing QR codes carry it. Until one is saved, the field offers the address this page is open on. */
export function ServerUrlSettings({ saved }: { saved?: string }) {
  const router = useRouter();
  const toast = useToast();
  const [value, setValue] = useState(saved ?? "");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!saved) setValue(window.location.origin);
  }, [saved]);

  const clean = parseServerUrl(value);
  const loopback = clean !== null && isLoopback(clean);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!clean) return setMessage("Enter a full address, like http://192.168.1.10:3010.");
    setBusy(true);
    const res = await fetch("/api/admin/settings/server-url", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ serverUrl: clean }) });
    setBusy(false);
    if (!res.ok) return setMessage("Could not save.");
    setMessage("");
    setValue(clean);
    toast("Server URL saved.");
    router.refresh();
  }

  async function clear() {
    setBusy(true);
    const res = await fetch("/api/admin/settings/server-url", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ serverUrl: null }) });
    setBusy(false);
    if (!res.ok) return setMessage("Could not clear.");
    setMessage("");
    toast("Server URL cleared.");
    router.refresh();
  }

  return (
    <form className="card" onSubmit={submit}>
      <div className="setting">
        <div>
          <strong>Server URL</strong>
          <small>How tablets reach this Server. Pairing QR codes carry it, so use an address tablets can open, not localhost.</small>
        </div>
      </div>
      <label className="field">
        <input value={value} onChange={(e) => { setValue(e.target.value); setMessage(""); }} placeholder=" " inputMode="url" autoComplete="off" spellCheck={false} />
        <span>Server URL</span>
      </label>
      {!saved && <small className="muted">Not saved yet. This is the address of the page you are on; save it to turn on pairing QR codes.</small>}
      {loopback && <small className="error">That address only works on this machine. Tablets can't reach it.</small>}
      {message && <small className="error" role="alert">{message}</small>}
      <div className="card-actions">
        {saved && <button type="button" className="danger" onClick={clear} disabled={busy}>Clear</button>}
        <span className="grow" />
        <button disabled={busy || value.trim() === (saved ?? "")}>{busy && <span className="loader" />}Save</button>
      </div>
    </form>
  );
}
