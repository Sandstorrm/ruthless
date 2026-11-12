"use client";
import { Segmented, SwitchRow } from "@/app/controls";
import { describeVolume, type UserVolume, type VolumeCap } from "@/lib/volume-rules";

const FIRST_CAP = 60;

/** A cap as the sliders show it: headphones never above the media cap, and stored only when lower. */
const tidy = (max: number, phones: number): VolumeCap => ({ maxPercent: max, ...(phones < max && { headphoneMaxPercent: phones }) });

function Sliders({ cap, disabled, onChange }: { cap: VolumeCap; disabled?: boolean; onChange: (cap: VolumeCap) => void }) {
  const phones = cap.headphoneMaxPercent ?? cap.maxPercent;
  return (
    <>
      <div className="setting">
        <div><strong>Media</strong><small>The loudest music, video and game sound can get, as a share of the tablet's range.</small></div>
        <div className="slider">
          <input type="range" min={0} max={100} step={5} aria-label="Media volume cap" value={cap.maxPercent} disabled={disabled} onChange={(e) => onChange(tidy(Number(e.target.value), phones))} />
          <output>{cap.maxPercent}%</output>
        </div>
      </div>
      <div className="setting">
        <div><strong>Headphones</strong><small>While the sound goes to headphones, wired or Bluetooth (a Bluetooth speaker counts too). Never above the media cap.</small></div>
        <div className="slider">
          <input type="range" min={0} max={cap.maxPercent} step={5} aria-label="Headphone volume cap" value={phones} disabled={disabled} onChange={(e) => onChange(tidy(cap.maxPercent, Number(e.target.value)))} />
          <output>{phones}%</output>
        </div>
      </div>
    </>
  );
}

/** The shared policy's volume cap: a switch, and the two sliders while it is on. */
export function SharedVolume({ value, disabled, title, onChange }: { value: VolumeCap | undefined; disabled?: boolean; title?: string; onChange: (cap: VolumeCap | undefined) => void }) {
  return (
    <>
      <SwitchRow label="Volume cap" hint="The tablet lowers the media volume again if it goes over." title={title} checked={value !== undefined} disabled={disabled} onChange={(on) => onChange(on ? { maxPercent: FIRST_CAP } : undefined)} />
      {value && <Sliders cap={value} disabled={disabled} onChange={onChange} />}
    </>
  );
}

/** A User's volume cap: follow the shared one, switch it off, or set their own. */
export function UserVolumeSetting({ value, shared, disabled, title, onChange }: { value: UserVolume; shared: VolumeCap | undefined; disabled?: boolean; title?: string; onChange: (v: UserVolume) => void }) {
  return (
    <>
      <div className="setting" title={title}>
        <div><strong>Volume cap</strong><small>The tablet lowers the media volume again if it goes over. Default follows the shared policy ({describeVolume(shared).toLowerCase()}).</small></div>
        <Segmented name="user-volume" label="Volume cap" value={value.kind} onChange={(kind) => onChange(kind === "set" ? { kind, cap: shared ?? { maxPercent: FIRST_CAP } } : { kind })} options={[
          { value: "default", label: "Default", disabled },
          ...(shared ? [{ value: "off" as const, label: "Off", disabled }] : []),
          { value: "set", label: "Custom", disabled },
        ]} />
      </div>
      {value.kind === "set" && <Sliders cap={value.cap} disabled={disabled} onChange={(cap) => onChange({ kind: "set", cap })} />}
    </>
  );
}
