"use client";
import Link from "next/link";
import { AddDock } from "./add-dock";
import { useDocks, type DocksPayload } from "./docks-ui";

/** The Home stat for Docks: how many are online, the Dock's name when there is one, and the way to add the first. */
export function HomeDock({ initial, serverUrlSet, showDockNames }: { initial: DocksPayload; serverUrlSet: boolean; showDockNames: boolean }) {
  const { docks } = useDocks(initial);
  const online = docks.filter((d) => d.online).length;
  const label = docks.length === 0 ? "No Dock yet" : docks.length === 1 ? `${showDockNames ? docks[0].name : "Dock"} is ${online ? "online" : "offline"}` : "docks online";
  return (
    <div className="stat dock-stat" data-bad={docks.length > 0 && online === 0 ? "true" : undefined}>
      <b>{online}<small>/{docks.length}</small></b>
      <span>{label}</span>
      {docks.length === 0 && (serverUrlSet
        ? <AddDock known={[]} serverUrlSet label="Add a Dock" className="stat-button" />
        : <small>Set the <Link href="/settings#server-url">Server URL</Link> to add one.</small>)}
    </div>
  );
}
