// The terminal interface: what the Dock is doing, the tablets it sees, its log, and a key to install it. No libraries,
// just ANSI. `render` and `handleKey` are pure so they can be tested; `startTui` owns the terminal.
import { emitKeypressEvents } from "node:readline";
import type { DockTablet } from "./api";
import { type LogLine, logToConsole, onLog, recentLogs, stamp, warn } from "./log";
import type { DockHandle, DockState } from "./service";
import { GUARD_PACKAGE } from "./provision";
import { nameOf } from "./version";

export type Mode = "main" | "log" | "confirm";
export interface View {
  mode: Mode;
  /** How many lines up from the newest the log is scrolled. 0 follows the newest. */
  scroll: number;
  notice: string;
}
export type Action = "quit" | "install" | null;
export interface Key {
  name?: string;
  ctrl?: boolean;
}

export const initialView = (): View => ({ mode: "main", scroll: 0, notice: "" });

const PAGE = 10;

export function handleKey(view: View, key: Key): { view: View; action: Action } {
  const same = { view, action: null as Action };
  if (key.ctrl && key.name === "c") return { view, action: "quit" };
  if (view.mode === "confirm") {
    if (key.name === "y") return { view: { ...view, mode: "main", notice: "" }, action: "install" };
    return { view: { ...view, mode: "main", notice: "Not installed." }, action: null };
  }
  const clear = { ...view, notice: "" };
  switch (key.name) {
    case "q": return { view, action: "quit" };
    case "i": return { view: { ...clear, mode: "confirm" }, action: null };
    case "l": return { view: { ...clear, mode: view.mode === "log" ? "main" : "log" }, action: null };
    case "escape": return view.mode === "log" ? { view: { ...clear, mode: "main" }, action: null } : { ...same, view: clear };
    case "up": return { view: { ...clear, scroll: view.scroll + 1 }, action: null };
    case "down": return { view: { ...clear, scroll: Math.max(0, view.scroll - 1) }, action: null };
    case "pageup": return { view: { ...clear, scroll: view.scroll + PAGE }, action: null };
    case "pagedown": return { view: { ...clear, scroll: Math.max(0, view.scroll - PAGE) }, action: null };
    case "end": return { view: { ...clear, scroll: 0 }, action: null };
    default: return same;
  }
}

const esc = (code: string) => (s: string) => `\x1b[${code}m${s}\x1b[0m`;
const bold = esc("1");
const dim = esc("2");
const green = esc("32");
const red = esc("31");
const yellow = esc("33");
const inverse = esc("7");

/** Cuts a plain line to `cols` columns, ending in an ellipsis when it was cut, and pads it to exactly that width. */
export function fit(text: string, cols: number): string {
  if (cols <= 0) return "";
  const t = text.length > cols ? `${text.slice(0, Math.max(0, cols - 1))}…` : text;
  return t.padEnd(cols);
}

const ago = (at: number, now: number) => {
  const s = Math.max(0, Math.round((now - at) / 1000));
  return s < 5 ? "just now" : s < 60 ? `${s}s ago` : `${Math.floor(s / 60)} min ago`;
};

/** What a tablet is, from what this Dock can see of it (the panel knows more, like which User it belongs to). */
export function describeTablet(t: DockTablet): string {
  if (t.busy) return t.busy;
  if (t.state === "unauthorized") return "Waiting for you to allow USB debugging on the device's screen";
  if (t.state === "no_debugging") return "USB debugging is off. Turn it on in Developer options";
  if (t.state === "adb_blocked") return "Plugged in, but this Dock's adb cannot see it. Is another adb server running?";
  if (t.state === "offline") return "Not answering. Unplug it and plug it in again";
  if (t.deviceOwner?.startsWith(`${GUARD_PACKAGE}/`)) return `Guard installed${t.guardVersion !== undefined ? ` (v${nameOf(t.guardVersion)})` : ""}`;
  if (t.deviceOwner) return "Another app is Device Owner";
  if ((t.accounts ?? 0) > 0) return `${t.accounts} account${t.accounts === 1 ? "" : "s"} signed in`;
  return "No Guard yet. Ready to set up";
}

function tabletLine(t: DockTablet): string {
  const name = t.model ?? t.serial;
  const battery = t.batteryPercent !== undefined ? `${t.batteryPercent}%${t.charging ? "+" : ""}` : "";
  return `  ${name}  ${t.serial === name ? "" : t.serial}  ${battery}  ${describeTablet(t)}`.replace(/\s{3,}/g, "  ");
}

/** `text` broken at spaces into lines of at most `cols` columns. */
function wrap(text: string, cols: number): string[] {
  const out: string[] = [];
  let line = "";
  for (const word of text.split(" ")) {
    if (line && line.length + 1 + word.length > cols) {
      out.push(line);
      line = word;
    } else line = line ? `${line} ${word}` : word;
  }
  return line ? [...out, line] : out;
}

/** The screen as exactly `rows` lines of exactly `cols` columns (colours do not count towards the width). */
export function render(state: DockState, logs: readonly LogLine[], view: View, size: { cols: number; rows: number }, now = Date.now()): string[] {
  const { cols, rows } = size;
  const out: string[] = [];
  const line = (text: string, style?: (s: string) => string) => out.push(style ? style(fit(text, cols)) : fit(text, cols));
  const logLine = (l: LogLine) => `  ${stamp(l.at)}  ${l.text}`;
  const logArea = (height: number): string[] => {
    const max = Math.max(0, logs.length - height);
    const top = Math.max(0, Math.min(max, max - view.scroll));
    return logs.slice(top, top + height).map((l) => fit(logLine(l), cols)).map((s, i) => (logs[top + i].level === "warn" ? yellow(s) : s));
  };

  const conn = state.connected ? "● connected" : "○ not connected";
  const left = fit(` Ruthless Dock ${nameOf(state.version)} · ${state.name}`, Math.max(0, cols - conn.length - 1));
  out.push(bold(fit(`${left}${conn} `, cols).replace(conn, (state.connected ? green : red)(conn))));

  if (view.mode === "log") {
    line(` Log (${view.scroll > 0 ? `${view.scroll} lines up, End for newest` : "following"})`, dim);
    out.push(...logArea(Math.max(0, rows - 3)));
  } else {
    line(` Server ${state.serverUrl}`, dim);
    line(` adb ${state.adbReady && state.adb ? `${state.adb.version} (${state.adb.source === "system" ? "this computer's" : "downloaded"})` : "starting..."}`
      + `  ·  ${state.reportError ? `Server not answering: ${state.reportError}` : state.lastReportAt ? `last report ${ago(state.lastReportAt, now)}` : "no report yet"}`, dim);
    out.push(fit("", cols));
    line(` Devices (${state.tablets.length})`, bold);
    if (state.tablets.length === 0) line("  None attached. Plug one in with a USB cable.", dim);
    // Devices get half the screen, and never push the log's heading or the keys off it.
    const room = Math.max(1, Math.min(Math.floor((rows - 8) / 2), rows - out.length - 4));
    let used = 0, shown = 0;
    for (const t of state.tablets) {
      const warning = t.notice ? wrap(t.notice.message, Math.max(20, cols - 6)).map((l, i) => `    ${i === 0 ? "!" : " "} ${l}`) : [];
      if (shown > 0 && used + 1 + warning.length > room) break;
      line(tabletLine(t));
      for (const w of warning.slice(0, room - used - 1)) line(w, yellow);
      used += 1 + warning.length;
      shown++;
    }
    if (state.tablets.length > shown) line(`  ... and ${state.tablets.length - shown} more`, dim);
    out.push(fit("", cols));
    line(" Log", bold);
    out.push(...logArea(Math.max(0, rows - out.length - 1)));
  }
  while (out.length < rows - 1) out.push(fit("", cols));
  const footer = view.mode === "confirm" ? " Install as a service? sudo asks for a password.  y yes  other key no"
    : view.notice ? ` ${view.notice}`
    : view.mode === "log" ? " ↑↓ PgUp PgDn scroll   End newest   l or Esc back   q quit"
    : " i install   l full log   ↑↓ scroll log   q quit";
  out.push(inverse(fit(footer, cols)));
  return out.slice(0, rows);
}

export interface TuiOptions {
  handle: DockHandle;
  /** Installs to start on boot. Resolves when the service is running (and this process is about to end). */
  install: (say: (text: string) => void, beforeStart: () => Promise<void>) => Promise<void>;
  stdin?: NodeJS.ReadStream;
  stdout?: NodeJS.WriteStream;
}

const ALT_ON = "\x1b[?1049h\x1b[?25l";
const ALT_OFF = "\x1b[?25h\x1b[?1049l";

/** Takes over the terminal until the user quits. Never returns on its own: it ends the process. */
export function startTui(o: TuiOptions): void {
  const stdin = o.stdin ?? process.stdin;
  const stdout = o.stdout ?? process.stdout;
  let view = initialView();
  let suspended = false;
  logToConsole(false);

  const draw = () => {
    if (suspended) return;
    const size = { cols: stdout.columns || 80, rows: stdout.rows || 24 };
    stdout.write(`\x1b[H${render(o.handle.state(), recentLogs(), view, size).join("\x1b[K\r\n")}\x1b[K`);
  };
  let pending: ReturnType<typeof setTimeout> | null = null;
  const later = () => {
    if (pending) return;
    pending = setTimeout(() => { pending = null; draw(); }, 80);
  };

  const enter = () => {
    suspended = false;
    stdout.write(ALT_ON);
    stdin.setRawMode(true);
    stdin.resume();
    draw();
  };
  const leave = () => {
    suspended = true;
    stdin.setRawMode(false);
    stdout.write(ALT_OFF);
  };
  const finish = (code: number, message?: string) => {
    leave();
    if (message) console.log(message);
    void o.handle.stop().finally(() => process.exit(code));
  };

  async function runInstall() {
    leave();
    let stopped = false;
    try {
      await o.install((t) => console.log(t), async () => { stopped = true; await o.handle.stop(); });
      process.exit(0);
    } catch (e) {
      const message = e instanceof Error ? e.message : String(e);
      if (stopped) {
        console.error(`Install failed after this Dock stopped: ${message}\nRun it again, or use the panel's install command.`);
        process.exit(1);
      }
      warn(`Install failed: ${message}`);
      enter();
    }
  }

  emitKeypressEvents(stdin);
  stdin.on("keypress", (_s: string, key: Key | undefined) => {
    if (suspended || !key) return;
    const r = handleKey(view, key);
    view = r.view;
    if (r.action === "quit") return finish(0);
    if (r.action === "install") return void runInstall();
    draw();
  });
  stdout.on("resize", draw);
  onLog(later);
  setInterval(draw, 1000).unref();
  enter();
}
