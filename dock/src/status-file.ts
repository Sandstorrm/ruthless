// What the running Dock writes down every few seconds, so `dock status` can say what it is doing without asking it.
import { mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import type { DockState } from "./service";
import type { DockTablet } from "./api";

export interface StatusFile {
  pid: number;
  /** When this was written (ms since 1970). */
  at: number;
  name: string;
  serverUrl: string;
  version: number;
  connected: boolean;
  adb?: DockState["adb"];
  tablets: DockTablet[];
  lastReportAt: number | null;
  reportError: string | null;
}

export const STATUS_EVERY_MS = 10_000;
/** A file older than this was left behind by a Dock that is not running any more. */
export const STATUS_STALE_MS = 3 * STATUS_EVERY_MS;

const file = (dataDir: string) => join(dataDir, "status.json");

export function writeStatus(dataDir: string, state: DockState, now = Date.now(), pid = process.pid): void {
  const status: StatusFile = {
    pid, at: now, name: state.name, serverUrl: state.serverUrl, version: state.version, connected: state.connected,
    adb: state.adbReady ? state.adb : undefined, tablets: state.tablets, lastReportAt: state.lastReportAt, reportError: state.reportError,
  };
  try {
    mkdirSync(dataDir, { recursive: true });
    const tmp = `${file(dataDir)}.tmp`;
    writeFileSync(tmp, JSON.stringify(status));
    renameSync(tmp, file(dataDir));
  } catch {
    // Only `dock status` reads this; the Dock does not depend on it.
  }
}

export function readStatus(dataDir: string): StatusFile | null {
  try {
    const raw = JSON.parse(readFileSync(file(dataDir), "utf8")) as Partial<StatusFile>;
    if (typeof raw.pid === "number" && typeof raw.at === "number" && Array.isArray(raw.tablets)) return raw as StatusFile;
  } catch {
    // Missing or half written: no Dock is running here.
  }
  return null;
}

/** Whether the file describes a Dock that is running now: written recently, by a process that still exists. */
export function isRunning(s: StatusFile | null, now = Date.now(), alive: (pid: number) => boolean = pidAlive): s is StatusFile {
  return !!s && now - s.at < STATUS_STALE_MS && alive(s.pid);
}

function pidAlive(pid: number): boolean {
  try {
    process.kill(pid, 0);
    return true;
  } catch (e) {
    return (e as NodeJS.ErrnoException).code === "EPERM"; // Exists, but belongs to someone else.
  }
}

/** Writes now and every few seconds. Returns a function that stops and removes the file. */
export function startStatusWriter(dataDir: string, state: () => DockState): () => void {
  writeStatus(dataDir, state());
  const timer = setInterval(() => writeStatus(dataDir, state()), STATUS_EVERY_MS);
  timer.unref();
  return () => {
    clearInterval(timer);
    rmSync(file(dataDir), { force: true });
  };
}
