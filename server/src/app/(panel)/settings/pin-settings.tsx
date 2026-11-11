"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

interface Row {
  scope: string;
  label: string;
  pin?: string;
}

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

function PinRow({ scope, label, pin, hint }: Row & { hint?: string }) {
  const router = useRouter();
  const [shown, setShown] = useState(false);
  const [message, setMessage] = useState("");

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const value = String(new FormData(form).get("pin")).trim();
    if (!/^\d{4,8}$/.test(value)) return setMessage("A PIN is 4 to 8 digits.");
    if (await savePin(scope, value)) {
      form.reset();
      setMessage("Saved.");
      router.refresh();
    } else {
      setMessage("Could not save.");
    }
  }

  async function remove() {
    if (await savePin(scope, null)) {
      setMessage("Removed.");
      router.refresh();
    } else {
      setMessage("Could not remove.");
    }
  }

  return (
    <tr>
      <td>{label}{hint && <small className="muted"> {hint}</small>}</td>
      <td>
        {pin ? (
          <>
            <code>{shown ? pin : "•".repeat(pin.length)}</code>{" "}
            <button type="button" className="link" onClick={() => setShown(!shown)}>{shown ? "Hide" : "Show"}</button>
          </>
        ) : (
          <span className="muted">not set</span>
        )}
      </td>
      <td>
        <form className="inline" onSubmit={submit}>
          <input name="pin" inputMode="numeric" pattern="\d{4,8}" maxLength={8} placeholder={pin ? "New PIN" : "Set PIN"} autoComplete="off" aria-label={`PIN for ${label}`} />
          <button>Save</button>
          {pin && <button type="button" className="secondary" onClick={remove}>Remove</button>}
        </form>
        {message && <small className="muted"> {message}</small>}
      </td>
    </tr>
  );
}

export function PinSettings({ shared, users }: { shared?: string; users: Row[] }) {
  return (
    <table>
      <thead><tr><th>For</th><th>PIN</th><th></th></tr></thead>
      <tbody>
        <PinRow scope="shared" label="Everyone" pin={shared} hint="shared PIN" />
        {users.map((u) => <PinRow key={u.scope} {...u} hint="overrides the shared PIN" />)}
      </tbody>
    </table>
  );
}
