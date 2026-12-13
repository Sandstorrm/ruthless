// The commands that pair a Dock with one code, for the panel's dialog and the setup page.
import { dockCommand, dockScript, dockSetupUrl, sha256Hex, typedUrl, type DockOs, type DockScriptMode } from "./dock-files";

/** `run` tries it without installing; `install` starts it on boot, which only Linux with systemd has. */
export interface DockCommands {
  linux: { run: string; install: string };
  macos: { run: string };
  /** The one-time setup link, as someone types it into another computer. */
  link: string;
}

export function dockCommands(serverUrl: string, bundleSha256: string, code: string): DockCommands {
  const command = (mode: DockScriptMode, os: DockOs) => dockCommand(mode, serverUrl, sha256Hex(dockScript(mode, serverUrl, bundleSha256)), code, os);
  return {
    linux: { run: command("run", "linux"), install: command("install", "linux") },
    macos: { run: command("run", "macos") },
    link: typedUrl(dockSetupUrl(serverUrl, code)),
  };
}
