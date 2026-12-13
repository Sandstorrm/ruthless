"use client";
import { useState, type ReactNode } from "react";
import { useReopen } from "@/app/jump";
import { ago } from "@/lib/ago";
import { versionName } from "@/lib/version-name";
import type { DeviceCard } from "@/lib/panel";
import { DeviceDialog, type SignInState } from "./device-dialog";
import { DeviceTile } from "./device-tile";

/**
 * A device of a User, wherever one is listed. The whole card opens the device dialog (live tools, rename, move, remove).
 * `signIn`: whether Quick sign in is on and which of its email and password are saved, for the dialog of a docked device.
 */
export function DeviceRow({ device: d, detail, signIn, actions, notes }: { device: DeviceCard; detail?: "os"; signIn?: SignInState; /** Controls shown beside the chips (the docking choice, in the docking subsection). */ actions?: ReactNode; /** An extra line under the facts. */ notes?: ReactNode }) {
  const [open, setOpen] = useState(false);
  const [startTab, setStartTab] = useState<"live" | "settings">();
  // Return, after a jump out of the popup: open it again on the tab it was on.
  useReopen(`device:${d.id}`, (was) => { setStartTab(was.tab as "live" | "settings"); setOpen(true); });
  const meta = [
    d.online ? undefined : d.lastSeenAt === null ? "Not seen yet" : `Seen ${ago(d.lastSeenAt)}`,
    d.batteryPercent !== undefined ? `${d.batteryPercent}%${d.charging ? " charging" : ""}` : undefined,
    detail === "os" ? d.osVersion : undefined,
    d.version !== null ? `Guard v${versionName(d.version)}` : undefined,
  ].filter(Boolean).join(" · ");
  return (
    <DeviceTile
      clickable
      deviceId={d.id}
      icon={d.icon}
      name={<button type="button" className="device-open" onClick={() => setOpen(true)} title="Live view, rename, move or remove this device">{d.name}</button>}
      meta={meta}
      chips={
        <>
          {d.timeout && <span className="chip warn">In timeout</span>}
          {d.removalRequestedAt !== null && <span className="chip warn">Removal pending</span>}
          {d.outdated && <span className="chip warn">Out of date</span>}
          {d.needsDock.length > 0 && <span className="chip warn">Needs a Dock</span>}
          {d.notice && <span className="chip warn">Needs you</span>}
          <span className={d.online ? "chip ok" : "chip"}>{d.online && <span className="dot" />}{d.online ? (d.docked ? "Docked" : "Online") : "Offline"}</span>
        </>
      }
      actions={actions}
      notes={notes}
      dialog={<DeviceDialog device={d} signIn={signIn ?? { enabled: true, email: false, password: false }} open={open} startTab={startTab} onClose={() => { setOpen(false); setStartTab(undefined); }} />}
    />
  );
}
