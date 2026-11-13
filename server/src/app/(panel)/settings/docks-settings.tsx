"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";
import type { TabletCard } from "@/lib/dock-tablets";
import type { DockCard } from "@/lib/panel";
import { AddDock } from "../add-dock";
import { SetupDialog, TabletRow, useDocks, type DocksPayload, type UserChoice } from "../docks-ui";

const ago = (ts: number | null) => {
  if (ts === null) return "never";
  const s = Math.max(0, Math.round((Date.now() - ts) / 1000));
  return s < 60 ? "just now" : s < 3600 ? `${Math.floor(s / 60)} min ago` : s < 86400 ? `${Math.floor(s / 3600)} h ago` : `${Math.floor(s / 86400)} d ago`;
};

function DockRow({ dock: d, serverVersion, showDockNames, onSetup }: { dock: DockCard; serverVersion: number; showDockNames: boolean; onSetup: (t: TabletCard) => void }) {
  const router = useRouter();
  const toast = useToast();
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);
  // The name is only shown when the Show Dock names setting is on; the version reads like the Guard's and the panel's.
  const name = showDockNames ? d.name : "Dock";
  const meta = [d.version !== null ? `Dock v${d.version}` : undefined, d.platform ?? undefined].filter(Boolean).join(" · ");

  async function revoke() {
    setBusy(true);
    const res = await fetch(`/api/admin/docks/${d.id}`, { method: "DELETE" });
    setBusy(false);
    setConfirm(false);
    toast(res.ok ? `${name} revoked.` : "Could not revoke the Dock.");
    router.refresh();
  }

  return (
    <div className="dock-entry">
      <div className="device">
        <div className="device-main">
          <span className="device-icon"><Icon name="desktop" /></span>
          <div className="device-text">
            <strong>{name}</strong>
            {meta && <span className="meta">{meta}</span>}
          </div>
        </div>
        <div className="device-side">
          {d.version !== null && d.version < serverVersion && <span className="chip warn">Out of date</span>}
          <span className={d.online ? "chip ok" : "chip"} title={d.online ? undefined : `Last seen ${ago(d.lastSeenAt)}`}>{d.online && <span className="dot" />}{d.online ? "Online" : "Offline"}</span>
          <button className="icon-btn" aria-label={`Revoke ${name}`} title="Revoke this Dock" onClick={() => setConfirm(true)}><Icon name="unlink" /></button>
        </div>
      </div>
      {d.tablets.length > 0 && (
        <div className="devices nested">
          {d.tablets.map((t) => <TabletRow key={t.serial} tablet={t} dockOnline={d.online} onSetup={onSetup} />)}
        </div>
      )}
      <ConfirmDialog open={confirm} title={`Revoke ${name}?`} confirmLabel="Revoke" busy={busy} onConfirm={revoke} onCancel={() => setConfirm(false)}>
        <p>Its token stops working at once and it stops reporting tablets. A Dock can install apps on tablets over ADB, so revoke one you no longer trust. To use that computer again, add it as a new Dock.</p>
      </ConfirmDialog>
    </div>
  );
}

/** The paired Docks, their tablets, and how to add one. */
export function DocksSettings({ initial, users, serverUrlSet, showDockNames }: { initial: DocksPayload; users: UserChoice[]; serverUrlSet: boolean; showDockNames: boolean }) {
  const { docks, serverVersion } = useDocks(initial);
  const [target, setTarget] = useState<TabletCard | null>(null);
  return (
    <div className="card">
      <div className="setting">
        <div>
          <strong>Paired Docks</strong>
          <small>Computers with ADB access to the tablets, usually the one that charges them overnight. A Dock finds tablets that are plugged in and sets up new ones. {!serverUrlSet && <>Set the <Link href="#server-url">Server URL</Link> before adding one.</>}</small>
        </div>
        <AddDock known={docks.map((d) => d.id)} serverUrlSet={serverUrlSet} />
      </div>
      {docks.length === 0 ? <p className="muted">No Docks yet.</p> : (
        <div className="docks-list">
          {docks.map((d) => <DockRow key={d.id} dock={d} serverVersion={serverVersion} showDockNames={showDockNames} onSetup={setTarget} />)}
        </div>
      )}
      <SetupDialog target={target} users={users} onClose={() => setTarget(null)} />
    </div>
  );
}
