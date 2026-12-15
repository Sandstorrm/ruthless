"use client";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { Modal } from "@/app/confirm-dialog";
import { Dropdown } from "@/app/dropdown";
import { Segmented } from "@/app/controls";
import { DockLink } from "@/app/dock-link";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";
import { canSetUp, needText, type TabletNeed } from "@/lib/dock-need";
import type { TabletCard } from "@/lib/dock-tablets";
import type { DockCard } from "@/lib/panel";
import { DeviceTile } from "./device-tile";
import { RefreshTabletButton } from "./refresh-tablet-button";

export interface DocksPayload {
  docks: DockCard[];
  serverVersion: number;
}

export interface UserChoice {
  id: string;
  name: string;
  devices: { id: string; name: string }[];
}

/** The Docks and the tablets they see, refreshed every few seconds while the page is open. `reload` reads them now. */
export function useDocks(initial: DocksPayload, everyMs = 4000): DocksPayload & { reload: () => Promise<void> } {
  const [data, setData] = useState(initial);
  useEffect(() => setData(initial), [initial]);
  const reload = useCallback(async () => {
    const res = await fetch("/api/admin/docks", { cache: "no-store" }).catch(() => null);
    if (res?.ok) setData((await res.json()) as DocksPayload);
  }, []);
  useEffect(() => {
    const timer = setInterval(() => { if (!document.hidden) void reload(); }, everyMs);
    return () => clearInterval(timer);
  }, [everyMs, reload]);
  return { ...data, reload };
}

const CHIP: Record<TabletNeed, { label: string; tone: string; pulse?: boolean }> = {
  new: { label: "Plugged in", tone: "info", pulse: true },
  reprovision: { label: "Set up again", tone: "info" },
  allow: { label: "Allow USB debugging", tone: "warn" },
  accounts: { label: "Accounts to clear", tone: "warn" },
  foreign_owner: { label: "Factory reset needed", tone: "bad" },
  no_debugging: { label: "USB debugging off", tone: "warn" },
  adb_blocked: { label: "adb can't see it", tone: "warn" },
  offline: { label: "Not answering", tone: "warn" },
  busy: { label: "Setting up", tone: "info" },
  set_up: { label: "Set up", tone: "ok" },
};

/** What the tablet calls itself (Device name in its Settings), else its model, else its serial. */
export const tabletName = (t: TabletCard) => t.name ?? t.model ?? t.serial;

/** One tablet a Dock can see: what it is, what it needs, a button to read it again, and the button when it can be set up. */
export function TabletRow({ tablet: t, dockName, dockOnline, onSetup, onRefreshed }: { tablet: TabletCard; dockName?: string; dockOnline: boolean; onSetup: (t: TabletCard) => void; onRefreshed?: () => void }) {
  // A Guard that is Device Owner but paired with nobody is not "set up" yet from the Server's side.
  const unpaired = t.need === "set_up" && !t.known;
  // What the Dock could not do itself (`DockNotice`): it outranks "Set up".
  const stuck = t.notice !== null && t.need === "set_up";
  const chip: { label: string; tone: string; pulse?: boolean } = stuck ? { label: "Needs you", tone: "warn" } : unpaired ? { label: "Not paired", tone: "info" } : CHIP[t.need];
  const meta = [
    t.androidVersion ? `Android ${t.androidVersion}` : undefined,
    t.batteryPercent !== null ? `${t.batteryPercent}%${t.charging ? " charging" : ""}` : undefined,
    t.known ? `Known as ${t.known.name}` : undefined,
    dockName ? `Seen by ${dockName}` : undefined,
  ].filter(Boolean).join(" · ");
  const startable = canSetUp(t.need) || unpaired;
  const open = () => onSetup(t);
  return (
    <DeviceTile
      icon="phone"
      clickable={startable && dockOnline}
      name={startable && dockOnline ? <button type="button" className="device-open" onClick={open}>{tabletName(t)}</button> : tabletName(t)}
      meta={meta}
      // A tablet that is simply ready needs no sentence: the badge says it is plugged in.
      notes={(t.need !== "new" || t.notice !== null || (startable && !dockOnline)) && (
        <>
          {t.notice !== null && <span className="meta why">{t.notice}</span>}
          {/* For a device adb cannot see, the Dock's own reason replaces the guess. */}
          {t.need !== "new" && !(stuck && t.known) && !(t.need === "adb_blocked" && t.notice !== null) && <span className="meta">{t.need === "busy" ? t.busy : unpaired ? "The Guard is installed, but this device is not paired with a User." : needText(t.need, t.accountTypes)}</span>}
          {startable && !dockOnline && <span className="meta why">This <DockLink /> is offline. Start the computer it runs on.</span>}
        </>
      )}
      chips={<span className={`chip ${chip.tone}`}>{t.need === "busy" && <span className="loader" />}{chip.pulse && <span className="dot" />}{chip.label}</span>}
      actions={
        <>
          {dockOnline && <RefreshTabletButton dockId={t.dockId} name={tabletName(t)} onDone={onRefreshed} />}
          {canSetUp(t.need) && <button disabled={!dockOnline} title={dockOnline ? undefined : "This Dock is offline"} onClick={open}>Set up device</button>}
          {unpaired && <button disabled={!dockOnline} title={dockOnline ? undefined : "This Dock is offline"} onClick={open}>Pair device</button>}
        </>
      }
    />
  );
}

type Phase = { kind: "form" } | { kind: "working"; commandId: string; dockId: string } | { kind: "failed"; detail: string };

/** Asks which User the tablet is for, then queues the setup and follows it to the end. */
export function SetupDialog({ target, users, onClose }: { target: TabletCard | null; users: UserChoice[]; onClose: () => void }) {
  const router = useRouter();
  const toast = useToast();
  const [phase, setPhase] = useState<Phase>({ kind: "form" });
  const [userId, setUserId] = useState("");
  const [newName, setNewName] = useState("");
  const [deviceName, setDeviceName] = useState("");
  const [replace, setReplace] = useState<"replace" | "add">("add");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState("");
  const last = useRef<TabletCard | null>(null);
  if (target) last.current = target;
  const tablet = target ?? last.current;
  // A tablet whose Guard is already Device Owner is only paired, not set up.
  const pairing = tablet?.need === "set_up";

  // A fresh form for each tablet.
  const key = target ? `${target.dockId}/${target.serial}` : "";
  useEffect(() => {
    if (!target) return;
    setPhase({ kind: "form" });
    setError("");
    setNewName("");
    setDeviceName(target.known?.name ?? tabletName(target));
    setUserId(target.known?.userId ?? users[0]?.id ?? "");
    setReplace(target.known && target.need !== "set_up" ? "replace" : "add");
    // Only when a different tablet is chosen, not whenever the lists refresh.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  const isNew = userId === "" && !pairing;
  const user = users.find((u) => u.id === userId);
  const existing = user?.devices ?? [];
  const replaceIds = replace === "replace" ? (target?.known && existing.some((d) => d.id === target.known!.id) ? [target.known.id] : existing.map((d) => d.id)) : [];

  // Follow the command until the Dock answers it.
  useEffect(() => {
    if (phase.kind !== "working") return;
    const { commandId, dockId } = phase;
    const serial = tablet?.serial;
    let stopped = false;
    setProgress("");
    const timer = setInterval(async () => {
      const [res, dockRes] = await Promise.all([
        fetch(`/api/admin/docks/${dockId}/commands`, { cache: "no-store" }).catch(() => null),
        fetch("/api/admin/docks", { cache: "no-store" }).catch(() => null),
      ]);
      if (stopped || !res?.ok) return;
      if (dockRes?.ok) {
        const { docks: now } = (await dockRes.json()) as DocksPayload;
        setProgress(now.find((d) => d.id === dockId)?.tablets.find((t) => t.serial === serial)?.busy ?? "");
      }
      const { commands } = (await res.json()) as { commands: { id: string; status: string; detail: string | null }[] };
      const c = commands.find((x) => x.id === commandId);
      if (!c || c.status === "pending") return;
      clearInterval(timer);
      if (c.status === "done") {
        toast(pairing ? "Device paired. The Guard is connecting." : "Device set up. Its Guard is paired.");
        onClose();
        router.refresh();
      } else {
        setPhase({ kind: "failed", detail: c.detail ?? (c.status === "expired" ? "The Dock did not pick it up in time." : "The Dock could not set the device up.") });
      }
    }, 1500);
    return () => { stopped = true; clearInterval(timer); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [phase]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!tablet) return;
    if (isNew && !newName.trim()) return setError("Give the new User a name.");
    if (pairing && !userId) return setError("Add a User first, then pair the device with them.");
    setBusy(true);
    setError("");
    const res = await fetch(`/api/admin/docks/${tablet.dockId}/tablets/${encodeURIComponent(tablet.serial)}/${pairing ? "pair" : "setup"}`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify(pairing
        ? { userId, deviceName: deviceName.trim() || "Device", deviceIcon: "phone" }
        : {
          ...(isNew ? { newUserName: newName.trim() } : { userId }), deviceName: deviceName.trim() || "Device", deviceIcon: "phone",
          ...(replaceIds.length > 0 && { replaceDeviceIds: replaceIds }),
        }),
    }).catch(() => null);
    setBusy(false);
    if (res?.status === 202) {
      const body = (await res.json()) as { commandId: string };
      return setPhase({ kind: "working", commandId: body.commandId, dockId: tablet.dockId });
    }
    const body = res ? ((await res.json().catch(() => ({}))) as { error?: string; need?: TabletNeed }) : {};
    setError(
      body.error === "name_taken" ? "A User with that name already exists."
      : body.error === "server_url_required" ? "Set the Server URL in Settings first, so the device knows where to pair."
      : body.error === "apk_missing" ? "This Server has no Guard APK to install."
      : body.error === "dock_offline" ? "The Dock is offline."
      : body.error === "already_paired" ? "This device is already paired with a device."
      : body.error === "unknown_user" ? "That User no longer exists."
      : body.error === "not_ready" && body.need ? needText(body.need, tablet.accountTypes)
      : "Could not start the setup.",
    );
  }

  const title = tablet ? `${pairing ? "Pair" : "Set up"} ${tabletName(tablet)}` : "Set up device";

  return (
    <Modal open={target !== null} title={title} onClose={() => { if (phase.kind !== "working") onClose(); }}>
      {phase.kind === "working" && (
        <>
          <p className="waiting"><span className="loader" />{progress || "Waiting for the Dock..."}</p>
          <p className="muted">{pairing ? "The Dock pairs the Guard with the User. Keep the device plugged in." : "The Dock installs the Guard, makes it Device Owner and pairs it. Keep the device plugged in. This takes a minute or two."}</p>
        </>
      )}
      {phase.kind === "failed" && (
        <>
          <p className="error" role="alert">{phase.detail}</p>
          <div className="card-actions">
            <button type="button" className="link" onClick={onClose}>Close</button>
            <button type="button" onClick={() => setPhase({ kind: "form" })}>Try again</button>
          </div>
        </>
      )}
      {phase.kind === "form" && (
        <form onSubmit={submit}>
          <p className="muted">{pairing ? "The Guard is already on this device. The Dock pairs it with the User you choose, who then gets their policy." : "The Dock installs the Guard on this device, makes it Device Owner and pairs it with the User you choose, who then gets their policy."}</p>
          <label className="field"><input value={deviceName} onChange={(e) => setDeviceName(e.target.value)} placeholder=" " maxLength={100} required autoComplete="off" /><span>Device name</span></label>
          <Dropdown
            variant="field" label="User" value={userId} onChange={(v) => { setUserId(v); setReplace("add"); }}
            options={[...users.map((u) => ({ value: u.id, label: u.name })), ...(pairing ? [] : [{ value: "", label: "New User..." }])]}
          />
          {isNew && <label className="field"><input value={newName} onChange={(e) => setNewName(e.target.value)} placeholder=" " maxLength={100} autoFocus autoComplete="off" /><span>New User's name</span></label>}
          {existing.length > 0 && !pairing && (
            <div className="setup-replace">
              <small className="muted">{user?.name} already has {existing.map((d) => d.name).join(", ")}.</small>
              <Segmented name="setup-replace" label="Existing devices" value={replace} onChange={setReplace} options={[
                { value: "replace", label: "Replace it" },
                { value: "add", label: "Add as another" },
              ]} />
              {replace === "replace" && <small className="muted">The old device is asked to remove its Guard once this one has paired. Its logs stay.</small>}
            </div>
          )}
          {error && <p className="error" role="alert">{error}</p>}
          <div className="card-actions">
            <button type="button" className="link" onClick={onClose}>Cancel</button>
            <button disabled={busy}>{busy && <span className="loader" />}{pairing ? "Pair device" : "Set up device"}</button>
          </div>
        </form>
      )}
    </Modal>
  );
}
