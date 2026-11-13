"use client";
import { Segmented, SwitchRow } from "@/app/controls";
import { describeDocking, FIRST_DOCKING, type DockingConfig, type UserDocking } from "@/lib/docking-rules";

function Fields({ config, disabled, onChange }: { config: DockingConfig; disabled?: boolean; onChange: (c: DockingConfig) => void }) {
  const penalty = config.penalty;
  return (
    <>
      <div className="setting">
        <div><strong>Docked by</strong><small>The tablet has to be docked, and charging, at this time of day. The Server's time zone is set in Settings.</small></div>
        <input type="time" aria-label="Docking deadline" value={config.deadline} disabled={disabled} onChange={(e) => e.target.value && onChange({ ...config, deadline: e.target.value })} />
      </div>
      <div className="setting">
        <div><strong>Stay docked for</strong><small>{config.durationMinutes > 0 ? `The tablet must stay docked for ${config.durationMinutes} min after the deadline.` : "0 means docked at the deadline is enough."}</small></div>
        <label className="unit-field"><input type="number" min={0} max={1440} step={5} aria-label="Minutes to stay docked" value={config.durationMinutes} disabled={disabled} onChange={(e) => onChange({ ...config, durationMinutes: Math.max(0, Math.min(1440, Math.round(Number(e.target.value) || 0))) })} /> min</label>
      </div>
      <div className="setting">
        <div><strong>If it is not docked</strong><small>{penalty.type === "restricted_day" ? "The next day, only always-on apps work until the daily reset." : "The next day, this much comes off every daily limit."}</small></div>
        <div className="inline-fields">
          <Segmented name="docking-penalty" label="Penalty" value={penalty.type} onChange={(type) => onChange({ ...config, penalty: type === "restricted_day" ? { type } : { type, minutes: 30 } })} options={[
            { value: "subtract_time", label: "Subtract time", disabled },
            { value: "restricted_day", label: "Restricted day", disabled },
          ]} />
          {penalty.type === "subtract_time" && (
            <label className="unit-field"><input type="number" min={1} max={1440} step={5} aria-label="Minutes to subtract" value={penalty.minutes} disabled={disabled} onChange={(e) => onChange({ ...config, penalty: { type: "subtract_time", minutes: Math.max(1, Math.min(1440, Math.round(Number(e.target.value) || 1))) } })} /> min</label>
          )}
        </div>
      </div>
    </>
  );
}

/** The shared policy's docking rule: a switch, and its settings while it is on. */
export function SharedDocking({ value, disabled, title, onChange }: { value: DockingConfig | undefined; disabled?: boolean; title?: string; onChange: (c: DockingConfig | undefined) => void }) {
  return (
    <>
      <SwitchRow label="Docking rule" hint="Checked by the Server with a Dock, at the deadline. A tablet that was not docked gets a penalty for the next day. A device can be left out on its User's page." title={title} checked={value !== undefined} disabled={disabled} onChange={(on) => onChange(on ? FIRST_DOCKING : undefined)} />
      {value && <Fields config={value} disabled={disabled} onChange={onChange} />}
    </>
  );
}

/** A User's docking rule: follow the shared one, switch it off, or set their own. */
export function UserDockingSetting({ value, shared, disabled, title, onChange }: { value: UserDocking; shared: DockingConfig | undefined; disabled?: boolean; title?: string; onChange: (v: UserDocking) => void }) {
  return (
    <>
      <div className="setting" title={title}>
        <div><strong>Docking rule</strong><small>Default follows the shared policy ({describeDocking(shared).toLowerCase()}).</small></div>
        <Segmented name="user-docking" label="Docking rule" value={value.kind} onChange={(kind) => onChange(kind === "set" ? { kind, config: shared ?? FIRST_DOCKING } : { kind })} options={[
          { value: "default", label: "Default", disabled },
          ...(shared ? [{ value: "off" as const, label: "Off", disabled }] : []),
          { value: "set", label: "Custom", disabled },
        ]} />
      </div>
      {value.kind === "set" && <Fields config={value.config} disabled={disabled} onChange={(config) => onChange({ kind: "set", config })} />}
    </>
  );
}
