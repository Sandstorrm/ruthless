"use client";
import Link from "next/link";
import { EmptyState } from "@/app/empty-state";
import type { DockCard } from "@/lib/panel";
import { versionName } from "@/lib/version-name";
import { AddDock } from "../add-dock";
import { useDocks, type DocksPayload } from "../docks-ui";
import { DeviceTile } from "../device-tile";
import { ForgetDockButton } from "../forget-dock-button";
import { RemoveDockButton } from "../remove-dock-button";
import { UpdateDockButton } from "../update-dock-button";

const ago = (ts: number | null) => {
  if (ts === null) return "never";
  const s = Math.max(0, Math.round((Date.now() - ts) / 1000));
  return s < 60 ? "just now" : s < 3600 ? `${Math.floor(s / 60)} min ago` : s < 86400 ? `${Math.floor(s / 3600)} h ago` : `${Math.floor(s / 86400)} d ago`;
};

function DockRow({ dock: d, serverVersion, showDockNames }: { dock: DockCard; serverVersion: number; showDockNames: boolean }) {
  // The name is only shown when the Show Dock names setting is on; the version reads like the Guard's and the panel's.
  const name = showDockNames ? d.name : "Dock";
  const meta = [d.version !== null ? `Dock v${versionName(d.version)}` : undefined, d.platform ?? undefined].filter(Boolean).join(" · ");
  const outdated = d.version !== null && d.version < serverVersion;
  const removing = d.removalRequestedAt !== null;

  return (
    <div className="dock-entry">
      <DeviceTile
        icon="desktop"
        name={name}
        meta={meta}
        notes={outdated && !d.canSelfManage && <span className="meta">Too old to update from here. Update it by hand once.</span>}
        chips={
          <>
            {removing && <span className="chip warn" title="Waiting for the Dock to remove itself">Removing</span>}
            {outdated && <span className="chip warn">Out of date</span>}
            <span className={d.online ? "chip ok" : "chip"} title={d.online ? undefined : `Last seen ${ago(d.lastSeenAt)}`}>{d.online && <span className="dot" />}{d.online ? "Online" : "Offline"}</span>
          </>
        }
        actions={
          <>
            {outdated && d.canSelfManage && d.online && !removing && d.version !== null && <UpdateDockButton dockId={d.id} name={name} version={serverVersion} />}
            {removing ? <ForgetDockButton dockId={d.id} name={name} /> : <RemoveDockButton dockId={d.id} name={name} online={d.online} canSelfManage={d.canSelfManage} />}
          </>
        }
      />
    </div>
  );
}

/** The paired Docks and how to add one. Their tablets are on Home. */
export function DocksSettings({ initial, serverUrlSet, showDockNames }: { initial: DocksPayload; serverUrlSet: boolean; showDockNames: boolean }) {
  const { docks, serverVersion } = useDocks(initial);
  return (
    <div className="card">
      <div className="setting">
        <div>
          <strong>Paired Docks</strong>
          <small>Computers with ADB access to the tablets, usually the one that charges them overnight. A Dock finds tablets that are plugged in and sets up new ones. {!serverUrlSet && <>Set the <Link href="#server-url">Server URL</Link> before adding one.</>}</small>
        </div>
        <AddDock known={docks.map((d) => d.id)} serverUrlSet={serverUrlSet} />
      </div>
      {docks.length === 0 ? <EmptyState inline title="No Docks yet.">Use Add a Dock.</EmptyState> : (
        <div className="docks-list">
          {docks.map((d) => <DockRow key={d.id} dock={d} serverVersion={serverVersion} showDockNames={showDockNames} />)}
        </div>
      )}
    </div>
  );
}
