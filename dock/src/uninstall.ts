// Removing the Dock from the computer it runs on (`uninstall_dock`, and the root-owned uninstaller that `dock install` writes).
import { execFile } from "node:child_process";
import { existsSync, readdirSync, rmSync, rmdirSync } from "node:fs";
import { join } from "node:path";
import { DOCK_DIRS, DOCK_FILES, UNINSTALL_SCRIPT } from "./install";
import { unlinkLauncher } from "./launcher";

/** How a command is run; rejects when it exits with an error. Tests replace it. */
export type RunCommand = (cmd: string, args: string[]) => Promise<void>;

export const runCommand: RunCommand = (cmd, args) =>
  new Promise((resolve, reject) => {
    execFile(cmd, args, { timeout: 30_000 }, (err) => (err ? reject(err) : resolve()));
  });

export interface UninstallOptions {
  dataDir: string;
  /** Running as a systemd service, which needs the root-owned uninstaller to be taken away. */
  service: boolean;
  isRoot?: boolean;
  run?: RunCommand;
  scriptExists?: () => boolean;
}

const asRoot = (o: UninstallOptions) => o.isRoot ?? process.getuid?.() === 0;
const serviceArgs = (o: UninstallOptions): [string, string[]] => (asRoot(o) ? [UNINSTALL_SCRIPT, ["--service-only"]] : ["sudo", ["-n", UNINSTALL_SCRIPT, "--service-only"]]);

/**
 * Whether this Dock can remove itself, checked before it says it will. Throws, for the panel, with what to do when it cannot:
 * a Dock installed before this existed has no uninstaller and no permission to run it, and gets both from one `dock install`.
 */
export async function checkUninstall(o: UninstallOptions): Promise<void> {
  if (!o.service) return; // A preview only has its own files to delete.
  const missing = "This Dock was installed before it could remove itself. On its computer run `dock install` once (it asks for sudo), then remove it again, or run: sudo ruthless-dock-uninstall";
  if (!(o.scriptExists ?? (() => existsSync(UNINSTALL_SCRIPT)))()) throw new Error(missing);
  if (asRoot(o)) return;
  try {
    await (o.run ?? runCommand)("sudo", ["-n", "-l", UNINSTALL_SCRIPT, "--service-only"]);
  } catch {
    throw new Error(missing);
  }
}

/** Deletes the Dock's own files from its data folder, then the folder if nothing else is in it. */
export function deleteDockFiles(dataDir: string): void {
  unlinkLauncher(dataDir); // Before the file that says where it is goes.
  for (const f of DOCK_FILES) rmSync(join(dataDir, f), { force: true });
  for (const d of DOCK_DIRS) rmSync(join(dataDir, d), { recursive: true, force: true });
  try {
    if (readdirSync(dataDir).length === 0) rmdirSync(dataDir);
  } catch {
    // Not there, or something else lives in it: left alone.
  }
}

/** Takes the service away (root does that part), then deletes the Dock's files. The caller stops the Dock's work first and exits after. */
export async function removeDock(o: UninstallOptions): Promise<void> {
  if (o.service) {
    const [cmd, args] = serviceArgs(o);
    await (o.run ?? runCommand)(cmd, args);
  }
  deleteDockFiles(o.dataDir);
}
