"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

/**
 * Asks a Dock to read its tablets again right now, and then reads the Dock's answer into the panel. For when the panel
 * shows something old: the Dock reports on its own every few seconds, but sometimes it gets stuck. One press refreshes
 * every tablet of that Dock. `onDone` runs afterwards whatever the answer was, so the list is read again either way.
 */
export function RefreshTabletButton({ dockId, name, onDone }: { dockId: string; name: string; onDone?: () => void }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);

  async function refresh() {
    setBusy(true);
    const res = await fetch(`/api/admin/docks/${dockId}/refresh`, { method: "POST" }).catch(() => null);
    const body = (await res?.json().catch(() => ({}))) as { refreshed?: boolean; error?: string };
    setBusy(false);
    onDone?.();
    if (!res) toast("Could not reach the Server.");
    else if (body.error === "dock_offline") toast("The Dock is offline.");
    else if (!res.ok) toast("Could not refresh.");
    else if (!body.refreshed) toast(`The Dock did not answer for ${name}. It may be stuck: restart it on its computer.`);
  }

  return (
    <button type="button" className="icon-btn" disabled={busy} aria-label={`Refresh ${name}`} title="Read this device again now" onClick={refresh}>
      {busy ? <span className="loader" /> : <Icon name="refresh" />}
    </button>
  );
}
