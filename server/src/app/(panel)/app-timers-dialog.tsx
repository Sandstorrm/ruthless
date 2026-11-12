"use client";
import { useState } from "react";
import { Segmented, SwitchRow } from "@/app/controls";
import { Modal } from "@/app/confirm-dialog";
import { DEFAULT_QUICK_GRANTS, describeTimers, describeWindow, newWindowId, parseMinutes, type AppTimers, type UserAppTimers, type Window, type WindowMode } from "@/lib/timer-rules";

const DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

/** One time window: when it applies, and whether the app only works inside it or is blocked inside it. */
function WindowEditor({ app, window: w, onChange, onRemove }: { app: string; window: Window; onChange: (w: Window) => void; onRemove: () => void }) {
  const toggle = (day: number) => onChange({ ...w, days: w.days.includes(day) ? w.days.filter((d) => d !== day) : [...w.days, day].sort((a, b) => a - b) });
  return (
    <div className="window">
      <Segmented compact name={`mode-${w.id}`} label="Window type" value={w.mode} onChange={(mode: WindowMode) => onChange({ ...w, mode })} options={[
        { value: "allow", label: "Only during" },
        { value: "block", label: "Blocked during" },
      ]} />
      <div className="days" role="group" aria-label={`Days for ${app}`}>
        {DAYS.map((name, i) => (
          <label key={name}><input type="checkbox" checked={w.days.includes(i + 1)} onChange={() => toggle(i + 1)} /><span>{name}</span></label>
        ))}
      </div>
      <div className="times">
        <input type="time" aria-label="From" value={w.from} onChange={(e) => e.target.value && onChange({ ...w, from: e.target.value })} />
        <span>to</span>
        <input type="time" aria-label="To" value={w.to} onChange={(e) => e.target.value && onChange({ ...w, to: e.target.value })} />
        <button type="button" className="link" onClick={onRemove}>Remove</button>
      </div>
      {w.days.length === 0 && <small className="warn-text">Pick at least one day, or this window never applies.</small>}
      {w.from === w.to && <small className="muted">The same start and end means the whole day.</small>}
      {w.to < w.from && <small className="muted">Ends after midnight, on the next day.</small>}
    </div>
  );
}

const newWindow = (app: string): Window => ({ id: newWindowId(app), mode: "allow", days: [1, 2, 3, 4, 5], from: "15:00", to: "18:00" });

function QuickGrants({ value, placeholder, onChange }: { value: number[]; placeholder: string; onChange: (v: number[]) => void }) {
  const [text, setText] = useState(value.join(", "));
  return (
    <div className="setting">
      <div><strong>Quick grant buttons</strong><small>Minutes for the buttons on the User page, separated by commas.</small></div>
      <input type="text" inputMode="numeric" aria-label="Quick grant minutes" placeholder={placeholder} value={text} onChange={(e) => { setText(e.target.value); onChange(parseMinutes(e.target.value)); }} />
    </div>
  );
}

type Common = { open: boolean; app: string; label: string; disabled?: boolean; onClose: () => void };
type SharedProps = Common & { scope: "shared"; value: AppTimers; onChange: (v: AppTimers) => void; quick: number[]; onQuick: (v: number[]) => void };
type UserProps = Common & {
  scope: "user";
  value: UserAppTimers;
  /** What the shared policy gives this app. */
  shared: AppTimers;
  onChange: (v: UserAppTimers) => void;
  quick: number[];
  sharedQuick: number[];
  onQuick: (v: number[]) => void;
};

/** The timers of one app: a daily limit, time windows and the quick grant buttons. Edits go straight into the policy draft. */
export function AppTimersDialog(props: SharedProps | UserProps) {
  const { open, app, label, onClose } = props;
  return (
    <Modal open={open} title={label} onClose={onClose} wide>
      {open && (props.scope === "shared" ? <SharedBody key={app} {...props} /> : <UserBody key={app} {...props} />)}
      <div className="card-actions"><button type="button" onClick={onClose}>Done</button></div>
    </Modal>
  );
}

function SharedBody({ app, value, onChange, quick, onQuick, disabled }: SharedProps) {
  const limited = value.limit !== undefined;
  return (
    <div className="timers-body">
      <SwitchRow label="Daily limit" hint="Total time in the app per day, shared across the User's devices. The app is suspended when it runs out, and counting starts again at the daily reset." checked={limited} disabled={disabled}
        onChange={(on) => onChange({ ...value, limit: on ? 30 : undefined })} />
      {limited && (
        <div className="setting">
          <div><strong>Minutes per day</strong><small>0 blocks the app all day.</small></div>
          <input type="number" min={0} max={1440} aria-label="Minutes per day" value={value.limit} onChange={(e) => onChange({ ...value, limit: Math.max(0, Math.min(1440, Math.floor(Number(e.target.value) || 0))) })} />
        </div>
      )}
      <h3>Time windows</h3>
      <p className="summary">With a window of &ldquo;only during&rdquo;, the app works just inside it. With &ldquo;blocked during&rdquo;, it is suspended inside it. Blocked wins when both apply.</p>
      {value.windows.map((w) => (
        <WindowEditor key={w.id} app={app} window={w} onChange={(nw) => onChange({ ...value, windows: value.windows.map((x) => (x.id === w.id ? nw : x)) })}
          onRemove={() => onChange({ ...value, windows: value.windows.filter((x) => x.id !== w.id) })} />
      ))}
      <button type="button" className="secondary" disabled={disabled} onClick={() => onChange({ ...value, windows: [...value.windows, newWindow(app)] })}>Add a window</button>
      <QuickGrants value={quick} placeholder={DEFAULT_QUICK_GRANTS.join(", ")} onChange={onQuick} />
    </div>
  );
}

function UserBody({ app, value, shared, onChange, quick, sharedQuick, onQuick, disabled }: UserProps) {
  const sharedLimit = shared.limit;
  const kind = value.limit.kind;
  return (
    <div className="timers-body">
      <div className="setting">
        <div><strong>Daily limit</strong><small>Total time in the app per day. Default follows the shared policy.</small></div>
        <Segmented compact name={`limit-${app}`} label="Daily limit" value={kind} onChange={(k) => onChange({ ...value, limit: k === "default" ? { kind: "default" } : k === "none" ? { kind: "none" } : { kind: "set", minutes: sharedLimit ?? 30 } })} options={[
          { value: "default", label: `Default ${sharedLimit === undefined ? "none" : `${sharedLimit} min`}`, disabled },
          { value: "none", label: "No limit", disabled: disabled || sharedLimit === undefined },
          { value: "set", label: "Custom", disabled },
        ]} />
      </div>
      {value.limit.kind === "set" && (
        <div className="setting">
          <div><strong>Minutes per day</strong><small>0 blocks the app all day.</small></div>
          <input type="number" min={0} max={1440} aria-label="Minutes per day" value={value.limit.minutes} onChange={(e) => onChange({ ...value, limit: { kind: "set", minutes: Math.max(0, Math.min(1440, Math.floor(Number(e.target.value) || 0))) } })} />
        </div>
      )}
      <h3>Time windows</h3>
      {shared.windows.map((w) => (
        <SwitchRow key={w.id} label={<>{describeWindow(w)} <span className="chip">Shared</span></>} hint="From the shared policy. Switch off to ignore it for this User." checked={!value.off.includes(w.id)} disabled={disabled}
          onChange={(on) => onChange({ ...value, off: on ? value.off.filter((id) => id !== w.id) : [...value.off, w.id] })} />
      ))}
      {value.own.map((w) => (
        <WindowEditor key={w.id} app={app} window={w} onChange={(nw) => onChange({ ...value, own: value.own.map((x) => (x.id === w.id ? nw : x)) })}
          onRemove={() => onChange({ ...value, own: value.own.filter((x) => x.id !== w.id) })} />
      ))}
      <button type="button" className="secondary" disabled={disabled} onClick={() => onChange({ ...value, own: [...value.own, newWindow(app)] })}>Add a window for this User</button>
      <QuickGrants value={quick} placeholder={(sharedQuick.length ? sharedQuick : DEFAULT_QUICK_GRANTS).join(", ")} onChange={onQuick} />
    </div>
  );
}

/** The one-line summary shown in the app table. */
export const summaryOf = describeTimers;
