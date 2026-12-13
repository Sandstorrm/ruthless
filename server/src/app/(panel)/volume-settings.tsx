"use client";
import type { ReactNode } from "react";
import { Segmented, SwitchRow } from "@/app/controls";
import { Slider } from "@/app/slider";
import { describeVolume, type UserVolume, type VolumeCap } from "@/lib/volume-rules";

const FIRST_CAP = 60;

/** A cap as the sliders show it: headphones never above the media cap, and stored only when lower. */
const tidy = (max: number, phones: number): VolumeCap => ({ maxPercent: max, ...(phones < max && { headphoneMaxPercent: phones }) });

function Sliders({ cap, disabled, onChange }: { cap: VolumeCap; disabled?: boolean; onChange: (cap: VolumeCap) => void }) {
  const phones = cap.headphoneMaxPercent ?? cap.maxPercent;
  return (
    <>
      <div className="setting">
        <div><strong>Media</strong><small>The loudest music, video and game sound can get, as a share of the device's range.</small></div>
        <div className="slider">
          <Slider min={0} max={100} step={5} label="Media volume cap" value={cap.maxPercent} disabled={disabled} format={(v) => `${v}%`} onChange={(v) => onChange(tidy(v, phones))} />
          <output>{cap.maxPercent}%</output>
        </div>
      </div>
      <div className="setting">
        <div><strong>Headphones</strong><small>While the sound goes to headphones, wired or Bluetooth (a Bluetooth speaker counts too). Never above the media cap.</small></div>
        <div className="slider">
          <Slider min={0} max={cap.maxPercent} step={5} label="Headphone volume cap" value={phones} disabled={disabled} format={(v) => `${v}%`} onChange={(v) => onChange(tidy(cap.maxPercent, v))} />
          <output>{phones}%</output>
        </div>
      </div>
    </>
  );
}

/** The shared policy's volume cap: a switch, and the two sliders while it is on. */
export function SharedVolume({ value, disabled, why, onChange }: { value: VolumeCap | undefined; disabled?: boolean; why?: ReactNode; onChange: (cap: VolumeCap | undefined) => void }) {
  return (
    <>
      <SwitchRow label="Volume cap" hint={<>The device lowers the media volume again if it goes over.{why}</>} checked={value !== undefined} disabled={disabled} onChange={(on) => onChange(on ? { maxPercent: FIRST_CAP } : undefined)} />
      {value && <div className="subsection"><Sliders cap={value} disabled={disabled} onChange={onChange} /></div>}
    </>
  );
}

/** A User's volume cap, worded like the other overrides: Default (follows the shared policy), On (their own sliders, starting as the shared ones) or Off. The sliders sit in a subsection while it is On. */
export function UserVolumeSetting({ value, shared, disabled, why, onChange }: { value: UserVolume; shared: VolumeCap | undefined; disabled?: boolean; why?: ReactNode; onChange: (v: UserVolume) => void }) {
  return (
    <>
      <div className="setting">
        <div><strong>Volume cap</strong><small>The device lowers the media volume again if it goes over. Default follows the shared policy ({describeVolume(shared).toLowerCase()}).{why}</small></div>
        <Segmented name="user-volume" label="Volume cap" value={value.kind} onChange={(kind) => onChange(kind === "set" ? { kind, cap: shared ?? { maxPercent: FIRST_CAP } } : { kind })} options={[
          { value: "default", label: `Default ${shared ? "On" : "Off"}`, disabled },
          { value: "set", label: "On", disabled },
          { value: "off", label: "Off", disabled },
        ]} />
      </div>
      {value.kind === "set" && <div className="subsection"><Sliders cap={value.cap} disabled={disabled} onChange={(cap) => onChange({ kind: "set", cap })} /></div>}
    </>
  );
}
