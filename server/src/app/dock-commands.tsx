"use client";
import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { copyText } from "@/lib/clipboard";
import { useViewSlide } from "./view-slide";
import type { DockCommands as Commands } from "@/lib/dock-commands";
import type { DockOs, DockScriptMode } from "@/lib/dock-files";

/**
 * The command that pairs a Dock, with a tab per system and a Copy button. Shown in the panel's Add a Dock dialog and on
 * the setup page a link opens on another computer.
 */
export function DockCommands({ commands, expiresAt, detect, children, actions }: {
  commands: Commands;
  expiresAt: number;
  /** Start on the system of the browser showing this: true on the setup page, which is opened on the Dock's computer. */
  detect?: boolean;
  /** Under the expiry line, inside the box. */
  children?: ReactNode;
  /** Buttons beside Copy. */
  actions?: ReactNode;
}) {
  const toast = useToast();
  const id = useId();
  const box = useRef<HTMLDivElement>(null);
  const [os, setOs] = useState<DockOs>("linux");
  const [mode, setMode] = useState<DockScriptMode>("run");
  useEffect(() => {
    if (detect && /Mac OS X|Macintosh/.test(navigator.userAgent) && !/iPhone|iPad|Mobile/.test(navigator.userAgent)) setOs("macos");
  }, [detect]);
  const bySystem = useViewSlide<HTMLDivElement>(os, ["linux", "macos"]);
  const byMode = useViewSlide<HTMLDivElement>(mode, ["run", "install"]);
  // Only Linux can install it, so a Mac is always on Try it.
  const command = os === "macos" ? commands.macos.run : commands.linux[mode];
  async function copy() {
    toast(await copyText(command, box.current?.closest("dialog")) ? "Command copied." : "Could not copy. Select the command and copy it by hand.");
  }

  return (
    <>
      <div className="pair-tabs">
        <Segmented name={`${id}-os`} label="System of the Dock computer" value={os} onChange={setOs} options={[
          { value: "linux", label: "Linux" },
          { value: "macos", label: "macOS" },
        ]} />
      </div>
      <div className="view" ref={bySystem}>
        {os === "linux" && (
          <Segmented name={`${id}-mode`} label="How to start the Dock" value={mode} onChange={setMode} options={[
            { value: "run", label: "Try it" },
            { value: "install", label: "Install" },
          ]} />
        )}
        <div className="view" ref={byMode}>
          <p className="muted">{os === "macos"
            ? "Paste it into Terminal. It runs the Dock from a folder called ruthless-dock in the current directory, for as long as that window stays open. Starting it on boot is only possible on Linux, so there is no Install here. The Linux command also works on a recent macOS."
            : mode === "run"
              ? "Runs the Dock from a folder called ruthless-dock in the current directory. Stop it with Ctrl+C; dock uninstall removes it."
              : "Keeps the Dock in ~/.local/share/ruthless-dock and starts it on boot as a systemd service (asks for sudo). Needs systemd."}</p>
          <div className="token" ref={box}>
            <code className="command">{command}</code>
            <small>One use. The code expires <LocalTime ts={expiresAt} />. It will not be shown again.</small>
            {children}
          </div>
        </div>
      </div>
      <div className="card-actions">
        {actions}
        <button type="button" onClick={copy}><Icon name="copy" />Copy</button>
      </div>
    </>
  );
}
