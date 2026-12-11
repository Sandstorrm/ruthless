"use client";
import { useState, type ReactNode } from "react";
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
          {d.removalRequestedAt !== null && <span className="chip warn">Removal pending</span>}
          {d.outdated && <span className="chip warn">Out of date</span>}
          <span className={d.online ? "chip ok" : "chip"}>{d.online && <span className="dot" />}{d.online ? (d.docked ? "Docked" : "Online") : "Offline"}</span>
        </>
      }
      actions={actions}
      notes={notes}
      dialog={<DeviceDialog device={d} signIn={signIn ?? { enabled: true, email: false, password: false }} open={open} onClose={() => setOpen(false)} />}
    />
  );
}
