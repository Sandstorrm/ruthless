"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { ConfirmDialog, Modal } from "@/app/confirm-dialog";
import { useToast } from "@/app/toast";

/** Sets or clears a PIN through the PIN endpoints, which change only the PIN. "shared" is everyone's PIN; a User id is that User's own. */
async function sendPin(scope: string, pin: string | null): Promise<boolean> {
  const url = scope === "shared" ? "/api/admin/policy/shared/pin" : `/api/admin/policy/users/${scope}/pin`;
  const res = await fetch(url, pin === null ? { method: "DELETE" } : { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ pin }) });
  return res.ok;
}

/**
 * The offline PIN as a row in the policy settings card. "shared" is everyone's PIN; a User id is that User's own, which
 * replaces the shared one. [inherited] says whether the shared PIN exists, for the words about what a cleared User PIN falls back to.
 */
export function PinRow({ scope, label, pin, hint, inherited }: { scope: string; label: string; pin?: string; hint: string; inherited?: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [clearing, setClearing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [shown, setShown] = useState(false);
  const [message, setMessage] = useState("");
  const isShared = scope === "shared";
  const who = isShared ? "everyone" : label;

  function close() {
    setOpen(false);
    setMessage("");
  }

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const value = String(new FormData(e.currentTarget).get("pin")).trim();
    if (!/^\d{4,8}$/.test(value)) return setMessage("A PIN is 4 to 8 digits.");
    setBusy(true);
    const ok = await sendPin(scope, value);
    setBusy(false);
    if (ok) {
      close();
      toast(`PIN saved for ${who}.`);
      router.refresh();
    } else {
      setMessage("Could not save.");
    }
  }

  async function clear() {
    setBusy(true);
    const ok = await sendPin(scope, null);
    setBusy(false);
    setClearing(false);
    if (ok) {
      toast(isShared ? "Shared PIN cleared." : inherited ? `PIN cleared for ${label}. They use the shared PIN.` : `PIN cleared for ${label}.`);
      router.refresh();
    } else {
      toast("Could not clear the PIN.");
    }
  }

  return (
    <div className="setting pin-setting">
      <div><strong>Offline PIN</strong><small>{hint}</small></div>
      <div className="pin-controls">
        {pin ? (
          <>
            <code className="pin-pill">{shown ? pin : "•".repeat(pin.length)}</code>
            <button type="button" className="link" onClick={() => setShown(!shown)} aria-pressed={shown}>{shown ? "Hide" : "Show"}</button>
          </>
        ) : !isShared && inherited ? (
          <span className="chip info">Using the shared PIN</span>
        ) : (
          <span className="chip">Not set</span>
        )}
        <button type="button" className="secondary" onClick={() => setOpen(true)}>{pin ? "Change" : "Set PIN"}</button>
        {pin && <button type="button" className="secondary" onClick={() => setClearing(true)}>Clear</button>}
      </div>

      <Modal open={open} title={pin ? `Change the PIN for ${who}` : `Set a PIN for ${who}`} onClose={close}>
        <form className="pin-form" onSubmit={submit}>
          <p className="muted">4 to 8 digits. Opens the offline panel on the tablet. Devices only receive a hash of it. Online devices get a changed PIN within a few seconds; offline ones at their next sync.</p>
          <input className="pin-input" name="pin" aria-label={pin ? "New PIN" : "PIN"} placeholder="••••" inputMode="numeric" pattern="\d{4,8}" maxLength={8} autoComplete="off" autoFocus />
          {message && <small className="error" role="alert">{message}</small>}
          <div className="card-actions">
            <button type="button" className="link" onClick={close}>Cancel</button>
            <button disabled={busy}>{busy && <span className="loader" />}Save</button>
          </div>
        </form>
      </Modal>

      <ConfirmDialog open={clearing} title={isShared ? "Clear the shared PIN?" : `Clear the PIN for ${label}?`} confirmLabel="Clear PIN" busy={busy} onConfirm={clear} onCancel={() => setClearing(false)}>
        {isShared ? (
          <>
            <p>Users who have their own PIN keep it. Everyone else has no PIN, so the offline panel on their tablets cannot be opened, and neither can the hidden screen that removes the Guard, until a PIN is set.</p>
          </>
        ) : inherited ? (
          <p>{label}&apos;s devices go back to the shared PIN. Online devices switch within a few seconds; offline ones at their next sync.</p>
        ) : (
          <p>There is no shared PIN to fall back to, so {label}&apos;s tablets have no PIN: the offline panel cannot be opened, and neither can the hidden screen that removes the Guard, until a PIN is set.</p>
        )}
      </ConfirmDialog>
    </div>
  );
}
