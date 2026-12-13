"use client";
import { useState, type ReactNode } from "react";
import { Segmented, SwitchRow } from "@/app/controls";
import { Modal } from "@/app/confirm-dialog";
import { describeTimers, describeWindow, newWindowId, type AppTimers, type UserAppTimers, type Window, type WindowMode } from "@/lib/timer-rules";
import { UsageNote } from "@/app/usage-note";
import { ReturnHere } from "@/app/jump";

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

/**
 * Bulk mode: the dialog edits a template that [onApply] then writes over the timers of `count` apps (those shown in the
 * list). It replaces what they had, so a template with no limit and no windows clears them.
 */
type Bulk = { count: number; onApply: () => void };
type Common = { open: boolean; app: string; label: string; disabled?: boolean; /** Said at the top while everything is greyed out. */ why?: ReactNode; /** Devices a daily limit cannot work on until they have been on a Dock. */ noUsage?: string[]; onClose: () => void; bulk?: Bulk; /** Shown above the settings, outside what `disabled` switches off. */ header?: ReactNode };
type SharedProps = Common & { scope: "shared"; value: AppTimers; onChange: (v: AppTimers) => void };
type UserProps = Common & {
  scope: "user";
  value: UserAppTimers;
  /** What the shared policy gives this app. */
  shared: AppTimers;
  onChange: (v: UserAppTimers) => void;
};

/** The timers of one app: a daily limit and time windows. Edits go straight into the policy draft. */
export function AppTimersDialog(props: SharedProps | UserProps) {
  const { open, app, label, onClose } = props;
  return (
    <Modal open={open} title={label} onClose={onClose} wide>
      {/* A jump from in here comes back to these timers. */}
      <ReturnHere value={{ key: "timers", label: app === "new" || app === "bulk" ? label : `${label} timers`, data: { app } }}>
      {open && props.header}
      {open && props.disabled && props.why && <p>{props.why}</p>}
      {open && props.bulk && <p className="summary">This replaces the timers of the {props.bulk.count} {props.bulk.count === 1 ? "app" : "apps"} shown in the list. With no limit and no windows set here, it clears them.</p>}
      {open && (props.scope === "shared" ? <SharedBody key={app} {...props} /> : <UserBody key={app} {...props} />)}
      {props.bulk ? (
        <div className="card-actions">
          <button type="button" className="link" onClick={onClose}>Cancel</button>
          <button type="button" disabled={props.bulk.count === 0} onClick={props.bulk.onApply}>Apply to {props.bulk.count} {props.bulk.count === 1 ? "app" : "apps"}</button>
        </div>
      ) : (
        <div className="card-actions"><button type="button" onClick={onClose}>Done</button></div>
      )}
      </ReturnHere>
    </Modal>
  );
}

function SharedBody({ app, value, onChange, disabled, noUsage = [], onClose }: SharedProps) {
  const limited = value.limit !== undefined;
  return (
    <div className="timers-body">
      <SwitchRow label="Daily limit" hint={<>Total time in the app per day, shared across the User&apos;s devices. The app is suspended when it runs out, and counting starts again at the daily reset. <UsageNote missing={noUsage} onLink={onClose} /></>} checked={limited} disabled={disabled}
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
    </div>
  );
}

function UserBody({ app, value, shared, onChange, disabled, bulk, noUsage = [], onClose }: UserProps) {
  const sharedLimit = shared.limit;
  const kind = value.limit.kind;
  return (
    <div className="timers-body">
      <div className="setting">
        <div><strong>Daily limit</strong><small>Total time in the app per day. Default follows the shared policy. <UsageNote missing={noUsage} onLink={onClose} />{sharedLimit === undefined && !bulk && <span className="why">No limit has nothing to lift: the shared policy sets none.</span>}</small></div>
        <Segmented compact name={`limit-${app}`} label="Daily limit" value={kind} onChange={(k) => onChange({ ...value, limit: k === "default" ? { kind: "default" } : k === "none" ? { kind: "none" } : { kind: "set", minutes: sharedLimit ?? 30 } })} options={[
          { value: "default", label: bulk ? "Default" : `Default ${sharedLimit === undefined ? "none" : `${sharedLimit} min`}`, disabled },
          { value: "none", label: "No limit", disabled: disabled || (sharedLimit === undefined && !bulk) },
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
    </div>
  );
}

/** The one-line summary shown in the app table. */
export const summaryOf = describeTimers;
