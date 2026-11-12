"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { ConfirmDialog, Modal } from "@/app/confirm-dialog";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { copyText } from "@/lib/clipboard";
import type { TabletCard } from "@/lib/dock-tablets";
import type { DockCard } from "@/lib/panel";
import { SetupDialog, TabletRow, useDocks, type DocksPayload, type UserChoice } from "../docks-ui";

const ago = (ts: number | null) => {
  if (ts === null) return "never";
  const s = Math.max(0, Math.round((Date.now() - ts) / 1000));
  return s < 60 ? "just now" : s < 3600 ? `${Math.floor(s / 60)} min ago` : s < 86400 ? `${Math.floor(s / 3600)} h ago` : `${Math.floor(s / 86400)} d ago`;
};

interface Code {
  code: string;
  expiresAt: number;
  run: string;
  install: string;
}

/** Makes a one-time code and the two commands that carry it. The Dock that uses one shows up in the list and closes the dialog. */
function AddDock({ known, serverUrlSet }: { known: string[]; serverUrlSet: boolean }) {
  const toast = useToast();
  const router = useRouter();
  const box = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [code, setCode] = useState<Code | null>(null);
  const [mode, setMode] = useState<"run" | "install">("run");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const before = useRef(new Set<string>());

  async function start() {
    setOpen(true);
    setError("");
    setCode(null);
    setBusy(true);
    before.current = new Set(known);
    const res = await fetch("/api/admin/docks/codes", { method: "POST" }).catch(() => null);
    setBusy(false);
    if (res?.status === 201) return setCode((await res.json()) as Code);
    const body = res ? ((await res.json().catch(() => ({}))) as { error?: string }) : {};
    setError(body.error === "server_url_required" ? "Set the Server URL first (above), so the command knows where to download the Dock from."
      : body.error === "dock_missing" ? "This Server was built without the Dock program, so it has nothing to hand out."
      : "Could not make a code.");
  }

  function close() {
    setOpen(false);
    setCode(null);
  }

  // While the code is on screen, watch for the Dock that uses it.
  useEffect(() => {
    if (!code) return;
    let stopped = false;
    const timer = setInterval(async () => {
      if (Date.now() > code.expiresAt) return clearInterval(timer);
      const res = await fetch("/api/admin/docks", { cache: "no-store" }).catch(() => null);
      if (stopped || !res?.ok) return;
      const { docks } = (await res.json()) as DocksPayload;
      const added = docks.find((d) => !before.current.has(d.id));
      if (!added) return;
      clearInterval(timer);
      close();
      toast(`${added.name} paired.`);
      router.refresh();
    }, 2000);
    return () => { stopped = true; clearInterval(timer); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [code]);

  const command = code ? code[mode] : "";
  async function copy() {
    toast(await copyText(command, box.current?.closest("dialog")) ? "Command copied." : "Could not copy. Select the command and copy it by hand.");
  }

  return (
    <>
      <button className="secondary" disabled={!serverUrlSet} title={serverUrlSet ? undefined : "Set the Server URL first"} onClick={start}><Icon name="plus" />Add a Dock</button>
      <Modal open={open} title="Add a Dock" onClose={close} wide>
        {busy && <p className="waiting"><span className="loader" />Making a code...</p>}
        {error && <p className="error" role="alert">{error}</p>}
        {code && (
          <>
            <p className="muted">Paste one command into a terminal on the computer that will hold the tablets' USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code.</p>
            <Segmented name="dock-mode" label="How to start the Dock" value={mode} onChange={setMode} options={[
              { value: "run", label: "Try it" },
              { value: "install", label: "Install" },
            ]} />
            <p className="muted">{mode === "run"
              ? "Runs the Dock from a folder called ruthless-dock in the current directory. Nothing is installed; stop it with Ctrl+C and delete the folder to remove it."
              : "Keeps the Dock in ~/.local/share/ruthless-dock and starts it on boot as a systemd service (asks for sudo). Linux with systemd only."}</p>
            <div className="token" ref={box}>
              <code className="command">{command}</code>
              <small>One use. The code expires <LocalTime ts={code.expiresAt} />. It will not be shown again.</small>
              <small className="waiting"><span className="loader" />Waiting for the Dock to pair. This closes when it does.</small>
            </div>
            <div className="card-actions">
              <button type="button" className="link" onClick={close}>Done</button>
              <button type="button" onClick={copy}><Icon name="copy" />Copy</button>
            </div>
          </>
        )}
        {!code && !busy && <div className="card-actions"><button type="button" className="link" onClick={close}>Close</button></div>}
      </Modal>
    </>
  );
}

function DockRow({ dock: d, serverVersion, onSetup }: { dock: DockCard; serverVersion: number; onSetup: (t: TabletCard) => void }) {
  const router = useRouter();
  const toast = useToast();
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);
  const meta = [
    d.platform ?? undefined, d.hostname && d.hostname !== d.name ? d.hostname : undefined, d.version !== null ? `v${d.version}` : undefined,
    d.adbSource ? (d.adbSource === "system" ? "adb from the system" : "adb downloaded") : undefined, d.online ? undefined : `Seen ${ago(d.lastSeenAt)}`,
  ].filter(Boolean).join(" · ");

  async function revoke() {
    setBusy(true);
    const res = await fetch(`/api/admin/docks/${d.id}`, { method: "DELETE" });
    setBusy(false);
    setConfirm(false);
    toast(res.ok ? `${d.name} revoked.` : "Could not revoke the Dock.");
    router.refresh();
  }

  return (
    <div className="dock-entry">
      <div className="device">
        <div className="device-main">
          <span className="device-icon"><Icon name="desktop" /></span>
          <div className="device-text">
            <strong>{d.name}</strong>
            {meta && <span className="meta">{meta}</span>}
          </div>
        </div>
        <div className="device-side">
          {d.version !== null && d.version < serverVersion && <span className="chip warn">Out of date</span>}
          <span className={d.online ? "chip ok" : "chip"}>{d.online && <span className="dot" />}{d.online ? "Online" : "Offline"}</span>
          <button className="icon-btn" aria-label={`Revoke ${d.name}`} title="Revoke this Dock" onClick={() => setConfirm(true)}><Icon name="unlink" /></button>
        </div>
      </div>
      {d.tablets.length > 0 && (
        <div className="devices nested">
          {d.tablets.map((t) => <TabletRow key={t.serial} tablet={t} dockOnline={d.online} onSetup={onSetup} />)}
        </div>
      )}
      <ConfirmDialog open={confirm} title={`Revoke ${d.name}?`} confirmLabel="Revoke" busy={busy} onConfirm={revoke} onCancel={() => setConfirm(false)}>
        <p>Its token stops working at once and it stops reporting tablets. A Dock can install apps on tablets over ADB, so revoke one you no longer trust. To use that computer again, add it as a new Dock.</p>
      </ConfirmDialog>
    </div>
  );
}

/** The paired Docks, their tablets, and how to add one. */
export function DocksSettings({ initial, users, serverUrlSet }: { initial: DocksPayload; users: UserChoice[]; serverUrlSet: boolean }) {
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
          {docks.map((d) => <DockRow key={d.id} dock={d} serverVersion={serverVersion} onSetup={setTarget} />)}
        </div>
      )}
      <SetupDialog target={target} users={users} onClose={() => setTarget(null)} />
    </div>
  );
}
