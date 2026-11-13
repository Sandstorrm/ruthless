"use client";
import Link from "next/link";
import { AddDock } from "./add-dock";
import { useDocks, type DocksPayload } from "./docks-ui";

/** The Home stat for Docks: how many devices are docked, whether the Dock is online, and the way to add the first. */
export function HomeDock({ initial, serverUrlSet }: { initial: DocksPayload; serverUrlSet: boolean }) {
  const { docks } = useDocks(initial);
  const online = docks.filter((d) => d.online).length;
  // Docked: paired to a device, answering over ADB and charging, on a Dock that is online (the same test as the Docked chip).
  const docked = new Set(docks.filter((d) => d.online).flatMap((d) => d.tablets).filter((t) => t.state === "device" && t.charging === true && t.known).map((t) => t.serial)).size;
  const label = docks.length === 0 ? "No Dock yet" : online === 0 ? (docks.length === 1 ? "Dock offline" : "Docks offline") : docked === 1 ? "device docked" : "devices docked";
  return (
    <div className="stat dock-stat" data-bad={docks.length > 0 && online === 0 ? "true" : undefined}>
      <b>{docked}</b>
      <span>{label}</span>
      {docks.length === 0 && (serverUrlSet
        ? <AddDock known={[]} serverUrlSet label="Add a Dock" className="stat-button" />
        : <small>Set the <Link href="/settings#server-url">Server URL</Link> to add one.</small>)}
    </div>
  );
}
