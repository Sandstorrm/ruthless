import { beforeEach, describe, expect, it } from "vitest";
import type { DockTablet } from "./api";
import { resetLog, type LogLine } from "./log";
import type { DockState } from "./service";
import { describeTablet, fit, handleKey, initialView, render, type View } from "./tui";
import { nameOf } from "./version";

beforeEach(resetLog);

// eslint-disable-next-line no-control-regex
const plain = (s: string) => s.replace(/\x1b\[[0-9;?]*[a-zA-Z]/g, "");

const state = (over: Partial<DockState> = {}): DockState => ({
  name: "storm", serverUrl: "http://10.0.0.10:3010", version: 24, connected: true, adbReady: true, adb: { version: "Android Debug Bridge version 1.0.41", source: "system" },
  tablets: [], lastReportAt: 1000, reportError: null, ...over,
});
const lines = (n: number): LogLine[] => Array.from({ length: n }, (_, i) => ({ at: 0, level: "info", text: `line ${i}` }));
const tablet = (over: Partial<DockTablet> = {}): DockTablet => ({ serial: "S1", adbSerial: "S1", state: "device", ...over });

describe("handleKey", () => {
  it("quits on q and on Ctrl+C", () => {
    expect(handleKey(initialView(), { name: "q" }).action).toBe("quit");
    expect(handleKey(initialView(), { name: "c", ctrl: true }).action).toBe("quit");
  });

  it("asks before installing, and only y goes ahead", () => {
    const asked = handleKey(initialView(), { name: "i" });
    expect(asked).toMatchObject({ action: null, view: { mode: "confirm" } });
    expect(handleKey(asked.view, { name: "y" }).action).toBe("install");
    const no = handleKey(asked.view, { name: "n" });
    expect(no).toMatchObject({ action: null, view: { mode: "main", notice: "Not installed." } });
    expect(handleKey(asked.view, { name: "q" }).action).toBeNull(); // Any other key is a no, q included.
    expect(handleKey(asked.view, { name: "c", ctrl: true }).action).toBe("quit");
  });

  it("switches the full log on and off, and scrolls it", () => {
    let v: View = initialView();
    v = handleKey(v, { name: "l" }).view;
    expect(v.mode).toBe("log");
    v = handleKey(v, { name: "up" }).view;
    v = handleKey(v, { name: "pageup" }).view;
    expect(v.scroll).toBe(11);
    v = handleKey(v, { name: "down" }).view;
    expect(v.scroll).toBe(10);
    expect(handleKey(v, { name: "end" }).view.scroll).toBe(0);
    expect(handleKey(v, { name: "escape" }).view.mode).toBe("main");
    expect(handleKey({ ...v, scroll: 0 }, { name: "down" }).view.scroll).toBe(0);
  });
});

describe("render", () => {
  const size = { cols: 70, rows: 20 };

  it("fills the screen exactly, whatever is on it", () => {
    for (const s of [state(), state({ tablets: [tablet(), tablet({ serial: "S2", adbSerial: "S2" })], connected: false })]) {
      for (const mode of ["main", "log", "confirm"] as const) {
        const out = render(s, lines(100), { ...initialView(), mode }, size);
        expect(out).toHaveLength(size.rows);
        for (const l of out) expect(plain(l)).toHaveLength(size.cols);
      }
    }
  });

  it("shows the Dock, the Server, adb, the tablets and the newest log lines", () => {
    const screen = render(state({ tablets: [tablet({ model: "SM-X610", serial: "RZ1", batteryPercent: 44, charging: true, accounts: 0 })] }), lines(100), initialView(), { cols: 120, rows: 20 }, 10000).map(plain).join("\n");
    expect(screen).toContain(`Ruthless Dock ${nameOf(24)} · storm`);
    expect(screen).toContain("● connected");
    expect(screen).toContain("http://10.0.0.10:3010");
    expect(screen).toContain("Android Debug Bridge version 1.0.41 (this computer's)");
    expect(screen).toContain("last report 9s ago");
    expect(screen).toContain("SM-X610  RZ1  44%+  No Guard yet. Ready to set up");
    expect(screen).toContain("line 99");
    expect(screen).not.toContain("line 0 ");
    expect(screen).toContain("i install");
  });

  it("says what is wrong: not connected, Server not answering, no tablets", () => {
    const screen = render(state({ connected: false, reportError: "fetch failed", adbReady: false, adb: undefined }), [], initialView(), size).map(plain).join("\n");
    expect(screen).toContain("○ not connected");
    expect(screen).toContain("Server not answering: fetch failed");
    expect(screen).toContain("adb starting...");
    expect(screen).toContain("None attached");
  });

  it("scrolls the log back, and shows the install question", () => {
    const view: View = { mode: "log", scroll: 5, notice: "" };
    const screen = render(state(), lines(100), view, size).map(plain).join("\n");
    expect(screen).toContain("line 94");
    expect(screen).not.toContain("line 99");
    expect(screen).toContain("5 lines up");
    expect(render(state(), [], { ...initialView(), mode: "confirm" }, size).map(plain).join("\n")).toContain("sudo asks for a password");
  });

  it("survives a tiny terminal", () => {
    const out = render(state({ tablets: [tablet()] }), lines(10), initialView(), { cols: 12, rows: 5 });
    expect(out).toHaveLength(5);
    for (const l of out) expect(plain(l)).toHaveLength(12);
  });
});

describe("a device that needs someone", () => {
  const needs = tablet({ model: "KB1008", deviceOwner: "me.sandstorm.ruthless.guard/x.Y", notice: { driver: "allwinner-background", message: "This device's maker stops the Guard in the background. Unlock the device while it is on the Dock and the Dock will allow it. On the device, open Settings > System > Background Manage and switch Guard on." } });

  it("shows the whole notice under it, wrapped to the screen", () => {
    const screen = render(state({ tablets: [needs] }), lines(100), initialView(), { cols: 60, rows: 30 }).map(plain);
    expect(screen).toHaveLength(30);
    expect(screen.every((l) => l.length === 60)).toBe(true);
    const all = screen.map((l) => l.trim().replace(/^! /, "")).join(" ").replace(/\s+/g, " ");
    expect(all).toContain(needs.notice!.message);
  });

  it("never pushes the keys off a short screen", () => {
    const out = render(state({ tablets: [needs, tablet({ serial: "S2", model: "Other" })] }), lines(100), initialView(), { cols: 70, rows: 12 }).map(plain);
    expect(out).toHaveLength(12);
    expect(out[11]).toContain("q quit");
    expect(out.join("\n")).toContain("... and 1 more");
  });
});

describe("describeTablet and fit", () => {
  it("says what each tablet needs, from what the Dock can see", () => {
    expect(describeTablet(tablet({ state: "unauthorized" }))).toMatch(/allow USB debugging/);
    expect(describeTablet(tablet({ state: "no_debugging" }))).toMatch(/USB debugging is off/);
    expect(describeTablet(tablet({ state: "adb_blocked" }))).toMatch(/another adb server/);
    expect(describeTablet(tablet({ state: "offline" }))).toMatch(/Not answering/);
    expect(describeTablet(tablet({ deviceOwner: "me.sandstorm.ruthless.guard/x.Y", guardVersion: 24 }))).toBe(`Guard installed (v${nameOf(24)})`);
    expect(describeTablet(tablet({ deviceOwner: "com.other/x.Y" }))).toMatch(/Another app/);
    expect(describeTablet(tablet({ accounts: 2 }))).toBe("2 accounts signed in");
    expect(describeTablet(tablet({ busy: "Installing the Guard" }))).toBe("Installing the Guard");
  });

  it("cuts and pads to a width", () => {
    expect(fit("abcdef", 4)).toBe("abc…");
    expect(fit("ab", 4)).toBe("ab  ");
    expect(fit("ab", 0)).toBe("");
  });
});
