"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Modal } from "@/app/confirm-dialog";
import { useToast } from "@/app/toast";

/** Policy documents are replaced whole, so each save reads the current one and changes only `pin`. */
async function savePin(scope: string, pin: string | null): Promise<boolean> {
  const url = scope === "shared" ? "/api/admin/policy/shared" : `/api/admin/policy/users/${scope}`;
  const current = await fetch(url);
  if (!current.ok) return false;
  const { version: _version, pin: _old, ...doc } = await current.json();
  void _version; void _old;
  const res = await fetch(url, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(pin === null ? doc : { ...doc, pin }) });
  return res.ok;
}

/** The offline PIN as a row in the policy settings card. "shared" is everyone's PIN; a User id is that User's override. */
export function PinRow({ scope, label, pin, hint }: { scope: string; label: string; pin?: string; hint: string }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [shown, setShown] = useState(false);
  const [message, setMessage] = useState("");
  const who = scope === "shared" ? "everyone" : label;

  function close() {
    setOpen(false);
    setMessage("");
  }

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const value = String(new FormData(e.currentTarget).get("pin")).trim();
    if (!/^\d{4,8}$/.test(value)) return setMessage("A PIN is 4 to 8 digits.");
    if (await savePin(scope, value)) {
      close();
      toast(`PIN saved for ${who}.`);
      router.refresh();
    } else {
      setMessage("Could not save.");
    }
  }

  async function remove() {
    if (await savePin(scope, null)) {
      close();
      toast(`PIN removed for ${who}.`);
      router.refresh();
    } else {
      setMessage("Could not remove.");
    }
  }

  return (
    <div className="setting">
      <div><strong>Offline PIN</strong><small>{hint}</small></div>
      <div className="pin-controls">
        {pin ? (
          <>
            <code className="pin-pill">{shown ? pin : "•".repeat(pin.length)}</code>
            <button type="button" className="link" onClick={() => setShown(!shown)} aria-pressed={shown}>{shown ? "Hide" : "Show"}</button>
          </>
        ) : (
          <span className="muted">Not set</span>
        )}
        <button type="button" className="secondary" onClick={() => setOpen(true)}>{pin ? "Change" : "Set PIN"}</button>
      </div>
      <Modal open={open} title={`Offline PIN for ${who}`} onClose={close}>
        <p className="muted">4 to 8 digits. Devices only receive a hash of it. Online devices get a changed PIN within a few seconds; offline ones at their next sync.</p>
        <form onSubmit={submit}>
          <label className="field">
            <input name="pin" inputMode="numeric" pattern="\d{4,8}" maxLength={8} placeholder=" " autoComplete="off" autoFocus />
            <span>{pin ? "New PIN" : "PIN"}</span>
          </label>
          {message && <small className="error" role="alert">{message}</small>}
          <div className="card-actions">
            {pin && <button type="button" className="danger" onClick={remove}>Remove PIN</button>}
            <span className="grow" />
            <button type="button" className="link" onClick={close}>Cancel</button>
            <button>Save</button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
