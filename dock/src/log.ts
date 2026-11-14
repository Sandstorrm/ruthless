// The Dock's log. Lines go to a ring buffer (the TUI reads it), to the data folder's dock.log, and to the terminal when
// no TUI is drawing there.
import { appendFileSync, mkdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";

export interface LogLine {
  at: number;
  level: "info" | "warn";
  text: string;
}

const KEEP_LINES = 500;
const FILE_LIMIT = 2_000_000;
const FILE_KEEP = 500_000;

let lines: LogLine[] = [];
let file: string | null = null;
let toConsole = true;
const listeners = new Set<() => void>();

export const recentLogs = (): readonly LogLine[] => lines;

/** Called after each new line. Returns a function that stops listening. */
export function onLog(fn: () => void): () => void {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

/** Writes to `path` from now on. A file past 2 MB is cut down to its last 500 KB first. */
export function logToFile(path: string): void {
  try {
    mkdirSync(dirname(path), { recursive: true });
    if (statSync(path, { throwIfNoEntry: false })?.size! > FILE_LIMIT) writeFileSync(path, readFileSync(path).subarray(-FILE_KEEP));
    file = path;
  } catch {
    file = null; // The log is a convenience; the Dock runs without it.
  }
}

/** Stops writing to the file, for a Dock that is deleting its files. */
export function stopLogToFile(): void {
  file = null;
}

/** Off while a full-screen interface owns the terminal. */
export function logToConsole(on: boolean): void {
  toConsole = on;
}

/** Forgets everything. For tests. */
export function resetLog(): void {
  lines = [];
  file = null;
  toConsole = true;
  listeners.clear();
}

export const stamp = (at: number) => new Date(at).toLocaleTimeString();

function add(level: LogLine["level"], text: string, at = Date.now()): void {
  const line = { at, level, text };
  lines = [...lines.slice(-(KEEP_LINES - 1)), line];
  if (file) {
    try {
      appendFileSync(file, `${new Date(at).toISOString()} ${level === "warn" ? "WARN" : "INFO"} ${text}\n`);
    } catch {
      file = null;
    }
  }
  if (toConsole) (level === "warn" ? console.warn : console.log)(`${stamp(at)}  ${text}`);
  for (const fn of listeners) fn();
}

export const log = (message: string): void => add("info", message);
export const warn = (message: string): void => add("warn", message);
