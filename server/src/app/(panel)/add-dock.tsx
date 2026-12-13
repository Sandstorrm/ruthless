"use client";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { Modal } from "@/app/confirm-dialog";
import { DockCommands } from "@/app/dock-commands";
import { Icon } from "@/app/icons";
import type { DockCommands as Commands } from "@/lib/dock-commands";
import type { DocksPayload } from "./docks-ui";

interface Code {
  code: string;
  expiresAt: number;
  run: string;
  install: string;
  macRun: string;
  link: string;
}

const commandsOf = (c: Code): Commands => ({ linux: { run: c.run, install: c.install }, macos: { run: c.macRun }, link: c.link });

/** Makes a one-time code and the commands that carry it. The Dock that uses one shows up in the list and closes the dialog. */
export function AddDock({ known, serverUrlSet, className = "secondary", label = "Add a Dock" }: {
  known: string[];
  serverUrlSet: boolean;
  className?: string;
  label?: string;
}) {
  const router = useRouter();
  const onHome = usePathname() === "/";
  const [open, setOpen] = useState(false);
  const [code, setCode] = useState<Code | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [paired, setPaired] = useState(false);
  const before = useRef(new Set<string>());

  async function start() {
    setOpen(true);
    setError("");
    setCode(null);
    setPaired(false);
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
      setCode(null);
      setPaired(true);
      router.refresh();
    }, 2000);
    return () => { stopped = true; clearInterval(timer); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [code]);

  return (
    <>
      <button type="button" className={className} disabled={!serverUrlSet} title={serverUrlSet ? undefined : "Set the Server URL first"} onClick={start}><Icon name="plus" />{label}</button>
      <Modal open={open} title="Add a Dock" onClose={close} wide>
        {paired && (
          <>
            <p>The Dock is paired.</p>
            <p className="muted">{onHome ? "Devices plugged into its computer show up on this page." : "Devices plugged into its computer show up on Home, where you can set them up."}</p>
            <div className="card-actions">
              <button type="button" className={onHome ? undefined : "link"} onClick={close}>{onHome ? "Done" : "Stay here"}</button>
              {!onHome && <button type="button" onClick={() => { close(); router.push("/"); }}>Go to Home</button>}
            </div>
          </>
        )}
        {busy && <p className="waiting"><span className="loader" />Making a code...</p>}
        {error && <p className="error" role="alert">{error}</p>}
        {code && (
          <>
            <p className="muted">Run one command in a terminal on the computer that will hold the devices&apos; USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code. Without Node.js 22 or newer it downloads its own copy next to the Dock; nothing else is installed. It also adds a dock command (dock help, dock status, dock logs).</p>
            <div className="setup-link">
              <strong>Setting up another computer?</strong>
              <span>Nothing to type out: open this on it and press Copy,</span>
              <code>{code.link}</code>
              <span>or run this in its terminal:</span>
              <code>curl -sL {code.link} | sh</code>
              <small>Works once, until the code expires. On Linux, end it with <code>sh -s install</code> to start the Dock on boot.</small>
            </div>
            <DockCommands commands={commandsOf(code)} expiresAt={code.expiresAt} actions={<button type="button" className="link" onClick={close}>Done</button>}>
              <small className="waiting"><span className="loader" />Waiting for the Dock to pair. This closes when it does.</small>
            </DockCommands>
          </>
        )}
        {!code && !busy && !paired && <div className="card-actions"><button type="button" className="link" onClick={close}>Close</button></div>}
      </Modal>
    </>
  );
}
