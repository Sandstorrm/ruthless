"use client";
import { Segmented, SwitchRow } from "@/app/controls";
import { Icon } from "@/app/icons";
import { useState } from "react";

/** What the PIN row is set to. "default" is no PIN of its own: the shared PIN for a User, none in the shared policy. */
export type PinMode = "default" | "on" | "off";

export const validPin = (digits: string) => /^\d{4,8}$/.test(digits);

/** Writes a PIN choice through the PIN endpoints, which change only the PIN. "shared" is everyone's PIN; a User id is that User's own. */
export async function sendPinChoice(scope: string, mode: PinMode, digits: string): Promise<boolean> {
  const url = scope === "shared" ? "/api/admin/policy/shared/pin" : `/api/admin/policy/users/${scope}/pin`;
  const init: RequestInit =
    mode === "default"
      ? { method: "DELETE" }
      : { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(mode === "off" ? { off: true } : { pin: digits }) };
  return (await fetch(url, init)).ok;
}

/**
 * The offline PIN as a row in the policy settings card, worded like the others: a switch in the shared policy,
 * Default / On / Off for a User (On is their own PIN, Off is none at all). The PIN itself is typed in a subsection
 * while the row is on. Nothing is sent from here: the policy editor keeps the choice with its other edits and
 * the Save bar writes it. [inherited] says whether the shared PIN exists, for what Default means for a User.
 */
export function PinRow({ isShared, hint, inherited, mode, digits, invalid, onMode, onDigits }: {
  isShared: boolean;
  hint: string;
  inherited?: boolean;
  mode: PinMode;
  digits: string;
  /** Save was tried with a PIN that is not 4 to 8 digits. */
  invalid: boolean;
  onMode: (mode: PinMode) => void;
  onDigits: (digits: string) => void;
}) {
  const [shown, setShown] = useState(false);
  return (
    <>
      {isShared ? (
        <SwitchRow label="Offline PIN" hint={hint} checked={mode === "on"} onChange={(on) => onMode(on ? "on" : "default")} />
      ) : (
        <div className="setting">
          <div><strong>Offline PIN</strong><small>{hint}</small></div>
          <Segmented name="user-pin" label="Offline PIN" value={mode} onChange={onMode} options={[
            { value: "default", label: `Default ${inherited ? "On" : "Off"}` },
            { value: "on", label: "On" },
            { value: "off", label: "Off" },
          ]} />
        </div>
      )}
      {mode === "on" && (
        <div className="subsection">
          <div className="setting">
            <div>
              <strong>PIN</strong>
              <small>{invalid ? <span className="error" role="alert">A PIN is 4 to 8 digits.</span> : "4 to 8 digits. Tablets only receive a hash of it."}</small>
            </div>
            <div className="pin-controls">
              <input className="pin-field" aria-label="PIN" aria-invalid={invalid} type={shown ? "text" : "password"} inputMode="numeric" maxLength={8} autoComplete="off" placeholder="••••" autoFocus={digits === ""} value={digits} onChange={(e) => onDigits(e.target.value.replace(/\D/g, ""))} />
              <button type="button" className="icon-btn" aria-label={shown ? "Hide PIN" : "Show PIN"} aria-pressed={shown} onClick={() => setShown(!shown)}><Icon name={shown ? "eyeOff" : "eye"} /></button>
            </div>
          </div>
        </div>
      )}
    </>
  );
}
