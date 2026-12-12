"use client";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { Modal } from "@/app/confirm-dialog";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { copyText } from "@/lib/clipboard";
import type { DocksPayload } from "./docks-ui";

interface Code {
  code: string;
  expiresAt: number;
  run: string;
  install: string;
}

/** Makes a one-time code and the two commands that carry it. The Dock that uses one shows up in the list and closes the dialog. */
export function AddDock({ known, serverUrlSet, className = "secondary", label = "Add a Dock", hideButton, onPaired }: {
  known: string[];
  serverUrlSet: boolean;
  className?: string;
  label?: string;
  /** Keeps the dialog mounted, and open if it is, without the button. */
  hideButton?: boolean;
  /** For use on top of another dialog: once the Dock has paired this one closes by itself, instead of offering to go Home. */
  onPaired?: () => void;
}) {
  const toast = useToast();
  const router = useRouter();
  const onHome = usePathname() === "/";
  const box = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [code, setCode] = useState<Code | null>(null);
  const [mode, setMode] = useState<"run" | "install">("run");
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
      if (onPaired) {
        setOpen(false);
        toast("Dock paired.");
        onPaired();
      } else setPaired(true);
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
      {!hideButton && <button type="button" className={className} disabled={!serverUrlSet} title={serverUrlSet ? undefined : "Set the Server URL first"} onClick={start}><Icon name="plus" />{label}</button>}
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
            <p className="muted">Paste one command into a terminal on the computer that will hold the devices' USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code. Without Node.js 22 or newer it downloads its own copy next to the Dock; nothing else is installed. It also adds a dock command (dock help, dock status, dock logs).</p>
            <Segmented name="dock-mode" label="How to start the Dock" value={mode} onChange={setMode} options={[
              { value: "run", label: "Try it" },
              { value: "install", label: "Install" },
            ]} />
            <p className="muted">{mode === "run"
              ? "Runs the Dock from a folder called ruthless-dock in the current directory. Stop it with Ctrl+C; dock uninstall removes it."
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
        {!code && !busy && !paired && <div className="card-actions"><button type="button" className="link" onClick={close}>Close</button></div>}
      </Modal>
    </>
  );
}
