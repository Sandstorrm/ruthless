"use client";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { useState } from "react";

/** What the PIN row is set to. "default" is no PIN of its own (a User follows the shared PIN). The shared policy is always "on": the PIN is not optional. */
export type PinMode = "default" | "on";

/** Six random digits, like the Server makes when no PIN is set. */
export function randomPin(): string {
  const [n] = crypto.getRandomValues(new Uint32Array(1));
  return String(n % 1_000_000).padStart(6, "0");
}

export const validPin = (digits: string) => /^\d{4,8}$/.test(digits);

/** Writes a PIN choice through the PIN endpoints, which change only the PIN. "shared" is everyone's PIN; a User id is that User's own. */
export async function sendPinChoice(scope: string, mode: PinMode, digits: string): Promise<boolean> {
  const url = scope === "shared" ? "/api/admin/policy/shared/pin" : `/api/admin/policy/users/${scope}/pin`;
  const init: RequestInit =
    mode === "default"
      ? { method: "DELETE" }
      : { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ pin: digits }) };
  return (await fetch(url, init)).ok;
}

/**
 * The offline PIN as a row in the policy settings card. It is not optional: the shared policy always has one (the Server
 * makes a random 6-digit PIN when none is set) and shows it as a field. A User is Default (the shared PIN) or Own PIN, and
 * choosing Own PIN fills in a random one to start from. Nothing is sent from here: the policy editor keeps the choice with
 * its other edits and the Save bar writes it.
 */
export function PinRow({ isShared, hint, mode, digits, invalid, onMode, onDigits }: {
  isShared: boolean;
  hint: string;
  mode: PinMode;
  digits: string;
  /** Save was tried with a PIN that is not 4 to 8 digits. */
  invalid: boolean;
  onMode: (mode: PinMode) => void;
  onDigits: (digits: string) => void;
}) {
  const [shown, setShown] = useState(false);
  const field = (
    <div className="pin-controls">
      <input className="pin-field" aria-label="PIN" aria-invalid={invalid} type={shown ? "text" : "password"} inputMode="numeric" maxLength={8} autoComplete="off" placeholder="••••" value={digits} onChange={(e) => onDigits(e.target.value.replace(/\D/g, ""))} />
      <button type="button" className="icon-btn" aria-label={shown ? "Hide PIN" : "Show PIN"} aria-pressed={shown} onClick={() => setShown(!shown)}><Icon name={shown ? "eyeOff" : "eye"} /></button>
      <button type="button" className="secondary" onClick={() => onDigits(randomPin())}>Random</button>
    </div>
  );
  const note = invalid ? <span className="error" role="alert">A PIN is 4 to 8 digits.</span> : "4 to 8 digits. Tablets only receive a hash of it.";
  if (isShared) {
    return (
      <div className="setting">
        <div><strong>Offline PIN</strong><small>{hint} {note}</small></div>
        {field}
      </div>
    );
  }
  return (
    <>
      <div className="setting">
        <div><strong>Offline PIN</strong><small>{hint}</small></div>
        <Segmented name="user-pin" label="Offline PIN" value={mode} onChange={(m) => { onMode(m); if (m === "on" && digits === "") onDigits(randomPin()); }} options={[
          { value: "default", label: "Default" },
          { value: "on", label: "Own PIN" },
        ]} />
      </div>
      {mode === "on" && (
        <div className="subsection">
          <div className="setting">
            <div><strong>PIN</strong><small>{note}</small></div>
            {field}
          </div>
        </div>
      )}
    </>
  );
}
