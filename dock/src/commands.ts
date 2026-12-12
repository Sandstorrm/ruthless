// The commands that look at or look after a Dock, as opposed to running one: status, logs, start/stop/restart, uninstall.
import { execFileSync } from "node:child_process";
import { closeSync, existsSync, openSync, readFileSync, readSync, statSync } from "node:fs";
import { join } from "node:path";
import { createInterface } from "node:readline/promises";
import { loadConfig } from "./config";
import { UNINSTALL_SCRIPT } from "./install";
import { unlinkLauncher } from "./launcher";
import { deleteDockFiles } from "./uninstall";
import { isRunning, readStatus } from "./status-file";
import { controlService, serviceState, type ServiceState } from "./systemd";
import { describeTablet } from "./tui";
import { VERSION, VERSION_NAME } from "./version";

type Out = (text: string) => void;

const ago = (at: number, now: number) => {
  const s = Math.max(0, Math.round((now - at) / 1000));
  return s < 5 ? "just now" : s < 60 ? `${s}s ago` : `${Math.floor(s / 60)} min ago`;
};

export interface StatusOptions {
  dataDir: string;
  out?: Out;
  now?: number;
  service?: () => ServiceState;
  alive?: (pid: number) => boolean;
  fetchFn?: typeof fetch;
}

/** Prints what this Dock is doing. Returns the exit status: 0 running and connected, 1 not, 2 not paired. */
export async function statusCommand(o: StatusOptions): Promise<number> {
  const out = o.out ?? ((t: string) => console.log(t));
  const now = o.now ?? Date.now();
  const config = loadConfig(o.dataDir);
  if (!config) {
    out(`Not paired. Pair it with: dock pair --server URL --code CODE\n(the code is in the Admin panel, Settings > Docks > Add a Dock)`);
    return 2;
  }
  const file = readStatus(o.dataDir);
  const running = isRunning(file, now, o.alive);
  const service = (o.service ?? serviceState)();

  let reachable = "not answering";
  try {
    const res = await (o.fetchFn ?? fetch)(`${config.serverUrl}/api/health`, { signal: AbortSignal.timeout(3_000) });
    if (res.ok) reachable = "answering";
  } catch {
    // Left as not answering.
  }

  out(`Ruthless Dock ${VERSION_NAME} (build ${VERSION}) · ${config.name}`);
  out(`Server    ${config.serverUrl} (${reachable})`);
  if (service !== "unavailable") out(`Service   ${service}${service === "not installed" ? " (dock install makes it start on boot)" : ""}`);
  if (!running) {
    out(`Dock      not running here${service === "running" ? "" : " (dock run, or dock start for the service)"}`);
    return 1;
  }
  out(`Dock      running (pid ${file.pid}), ${file.connected ? "connected to the Server" : "not connected to the Server"}${file.reportError ? `, Server not answering reports: ${file.reportError}` : file.lastReportAt ? `, last report ${ago(file.lastReportAt, now)}` : ""}`);
  out(`adb       ${file.adb ? `${file.adb.version} (${file.adb.source === "system" ? "this computer's" : "downloaded"})` : "starting"}`);
  out(`Devices   ${file.tablets.length === 0 ? "none attached" : file.tablets.length}`);
  for (const t of file.tablets) out(`  ${t.model ?? t.serial}${t.model ? ` (${t.serial})` : ""}${t.batteryPercent !== undefined ? `  ${t.batteryPercent}%${t.charging ? "+" : ""}` : ""}  ${describeTablet(t)}`);
  return file.connected ? 0 : 1;
}

export interface LogsOptions {
  dataDir: string;
  lines: number;
  follow: boolean;
  out?: Out;
  /** Ends the follow loop (tests). */
  signal?: AbortSignal;
}

/** Prints the end of dock.log; with `follow`, keeps printing what is added until stopped. */
export async function logsCommand(o: LogsOptions): Promise<void> {
  const out = o.out ?? ((t: string) => console.log(t));
  const file = join(o.dataDir, "dock.log");
  if (!existsSync(file)) {
    out("No log yet. The Dock writes dock.log when it runs.");
    if (!o.follow) return;
  }
  let pos = 0;
  if (existsSync(file)) {
    const text = readFileSync(file, "utf8");
    pos = Buffer.byteLength(text);
    const lines = text.split("\n");
    if (lines.at(-1) === "") lines.pop();
    for (const l of o.lines === 0 ? [] : lines.slice(-o.lines)) out(l);
  }
  if (!o.follow) return;
  while (!o.signal?.aborted) {
    await new Promise((r) => setTimeout(r, 400));
    const size = statSync(file, { throwIfNoEntry: false })?.size;
    if (size === undefined) continue;
    if (size < pos) pos = 0; // The Dock cut the file down.
    if (size === pos) continue;
    const fd = openSync(file, "r");
    try {
      const buf = Buffer.alloc(size - pos);
      readSync(fd, buf, 0, buf.length, pos);
      pos = size;
      const lines = buf.toString("utf8").split("\n");
      if (lines.at(-1) === "") lines.pop();
      for (const l of lines) out(l);
    } finally {
      closeSync(fd);
    }
  }
}

/** start, stop or restart the installed service. Throws, with what to do, when there is none. */
export function serviceCommand(action: "start" | "stop" | "restart", o: { state?: () => ServiceState; control?: typeof controlService; out?: Out } = {}): void {
  const out = o.out ?? ((t: string) => console.log(t));
  const state = (o.state ?? serviceState)();
  if (state === "unavailable") throw new Error("The service is for Linux with systemd. Keep running the Dock from a terminal instead.");
  if (state === "not installed") throw new Error("The Dock is not installed as a service. Run dock install first.");
  if (action === "start" && state === "running") return void out("The service is already running.");
  if (action === "stop" && state === "stopped") return void out("The service is already stopped.");
  (o.control ?? controlService)(action);
  out(action === "stop" ? "Stopped." : action === "start" ? "Started." : "Restarted.");
}

async function confirm(question: string): Promise<boolean> {
  const rl = createInterface({ input: process.stdin, output: process.stdout });
  try {
    return /^y(es)?$/i.test((await rl.question(`${question} [y/N] `)).trim());
  } finally {
    rl.close();
  }
}

export interface UninstallCommandOptions {
  dataDir: string;
  yes: boolean;
  out?: Out;
  ask?: (question: string) => Promise<boolean>;
  interactive?: boolean;
  scriptExists?: () => boolean;
  /** Runs the root-owned uninstaller. */
  runUninstaller?: () => void;
  unlink?: (dataDir: string) => void;
  removeFiles?: (dataDir: string) => void;
}

/** Removes the service and the Dock's files from this computer. The panel's copy of the Dock stays until it is removed there. */
export async function uninstallCommand(o: UninstallCommandOptions): Promise<void> {
  const out = o.out ?? ((t: string) => console.log(t));
  const hasScript = (o.scriptExists ?? (() => existsSync(UNINSTALL_SCRIPT)))();
  if (!o.yes) {
    if (!(o.interactive ?? (process.stdin.isTTY && process.stdout.isTTY))) throw new Error("This removes the Dock from this computer. Run it in a terminal, or add --yes.");
    if (!(await (o.ask ?? confirm)(`Remove the Dock${hasScript ? " service" : ""} and its files from this computer?`))) return void out("Nothing was removed.");
  }
  if (hasScript) {
    // Root's uninstaller stops the service and deletes the files; the launcher is the user's, so it goes first.
    (o.unlink ?? unlinkLauncher)(o.dataDir);
    (o.runUninstaller ?? runUninstaller)(); // Its own last words say it is gone.
    return;
  }
  (o.removeFiles ?? deleteDockFiles)(o.dataDir);
  out("The Ruthless Dock is removed from this computer. If the panel still lists it, remove it there too (Settings > Docks).");
}

function runUninstaller(): void {
  const root = process.getuid?.() === 0;
  if (root) execFileSync(UNINSTALL_SCRIPT, { stdio: "inherit" });
  else execFileSync("sudo", [UNINSTALL_SCRIPT], { stdio: "inherit" });
}
