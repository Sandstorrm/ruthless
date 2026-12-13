"use client";
import type { ReactNode } from "react";
import { Segmented } from "@/app/controls";
import type { components } from "@/generated/schema";

export type TimeoutDoc = components["schemas"]["TimeoutSettings"];
type Allow = NonNullable<TimeoutDoc["allow"]>;

const ALLOW_LABEL: Record<Allow, string> = { none: "Nothing", emergency: "Emergency calls", phone: "Phone", always: "Phone and Always apps" };
const ALLOW_HINT: Record<Allow, string> = {
  none: "Nothing can be opened, not even an emergency call from this screen. A call that comes in can still be answered.",
  emergency: "A button for emergency calls, and nothing else.",
  phone: "Emergency calls and the Phone app.",
  always: "Emergency calls, the Phone app and the apps set to Always.",
};
const ALLOWS: Allow[] = ["none", "emergency", "phone", "always"];
const WARNINGS = [0, 1, 5, 10];
const warningLabel = (m: number) => (m === 0 ? "None" : `${m} min`);
const DEFAULT_MESSAGE = "This device is in a timeout.";

/** Only what is set, in a fixed order, or nothing at all: what is saved, and what a draft is compared by. */
export function timeoutDoc(t: TimeoutDoc | undefined): TimeoutDoc | undefined {
  const out: TimeoutDoc = { ...(t?.allow !== undefined && { allow: t.allow }), ...(t?.warnMinutes !== undefined && { warnMinutes: t.warnMinutes }), ...(t?.message ? { message: t.message } : {}) };
  return Object.keys(out).length ? out : undefined;
}

function Intro({ why }: { why?: ReactNode }) {
  return (
    <div className="setting" id="timeout">
      <div><strong>Timeout</strong><small>A locked screen over the whole device, started from a User&apos;s page. This is what it does.{why}</small></div>
    </div>
  );
}

const warnOptions = (value: number) => [...new Set([...WARNINGS, value])].sort((a, b) => a - b);

/** What a timeout does, in the shared policy. */
export function SharedTimeout({ value, disabled, why, onChange }: { value: TimeoutDoc; disabled?: boolean; why?: ReactNode; onChange: (v: TimeoutDoc) => void }) {
  const allow = value.allow ?? "none";
  const warn = value.warnMinutes ?? 0;
  return (
    <>
      <Intro why={why} />
      <div className="subsection">
        <div className="setting">
          <div><strong>Still usable</strong><small>{ALLOW_HINT[allow]}</small></div>
          <Segmented name="timeout-allow" label="Still usable in a timeout" value={allow} onChange={(v) => onChange({ ...value, allow: v })} options={ALLOWS.map((a) => ({ value: a, label: ALLOW_LABEL[a], disabled }))} />
        </div>
        <div className="setting">
          <div><strong>Warning first</strong><small>{warn ? `The device says it is about to lock, ${warn} min ahead.` : "It locks at once."}</small></div>
          <Segmented name="timeout-warn" label="Warning before a timeout" value={String(warn)} onChange={(v) => onChange({ ...value, warnMinutes: Number(v) })} options={warnOptions(warn).map((m) => ({ value: String(m), label: warningLabel(m), disabled }))} />
        </div>
        <div className="setting">
          <div><strong>Message</strong><small>Shown on the locked screen.</small></div>
          <input className="message-input" aria-label="Timeout message" maxLength={200} placeholder={DEFAULT_MESSAGE} value={value.message ?? ""} disabled={disabled} onChange={(e) => onChange({ ...value, message: e.target.value })} />
        </div>
      </div>
    </>
  );
}

/** A User's own choices: each follows the shared policy on Default. */
export function UserTimeout({ value, shared, disabled, why, onChange }: { value: TimeoutDoc; shared: TimeoutDoc | undefined; disabled?: boolean; why?: ReactNode; onChange: (v: TimeoutDoc) => void }) {
  const sharedAllow = shared?.allow ?? "none";
  const sharedWarn = shared?.warnMinutes ?? 0;
  const sharedMessage = shared?.message || DEFAULT_MESSAGE;
  const set = <K extends keyof TimeoutDoc>(key: K, v: TimeoutDoc[K] | undefined) => {
    const next = { ...value, [key]: v };
    if (v === undefined) delete next[key];
    onChange(next);
  };
  return (
    <>
      <Intro why={why} />
      <div className="subsection">
        <div className="setting">
          <div><strong>Still usable</strong><small>{ALLOW_HINT[value.allow ?? sharedAllow]}</small></div>
          <Segmented name="user-timeout-allow" label="Still usable in a timeout" value={value.allow ?? "inherit"} onChange={(v) => set("allow", v === "inherit" ? undefined : v)} options={[
            { value: "inherit", label: `Default ${ALLOW_LABEL[sharedAllow]}`, disabled },
            ...ALLOWS.map((a) => ({ value: a, label: ALLOW_LABEL[a], disabled })),
          ]} />
        </div>
        <div className="setting">
          <div><strong>Warning first</strong><small>How long the device says it is about to lock.</small></div>
          <Segmented name="user-timeout-warn" label="Warning before a timeout" value={value.warnMinutes === undefined ? "inherit" : String(value.warnMinutes)} onChange={(v) => set("warnMinutes", v === "inherit" ? undefined : Number(v))} options={[
            { value: "inherit", label: `Default ${warningLabel(sharedWarn)}`, disabled },
            ...warnOptions(value.warnMinutes ?? 0).map((m) => ({ value: String(m), label: warningLabel(m), disabled })),
          ]} />
        </div>
        <div className="setting">
          <div><strong>Message</strong><small>Shown on the locked screen. Left empty, it is the shared one.</small></div>
          <input className="message-input" aria-label="Timeout message" maxLength={200} placeholder={sharedMessage} value={value.message ?? ""} disabled={disabled} onChange={(e) => set("message", e.target.value || undefined)} />
        </div>
      </div>
    </>
  );
}
