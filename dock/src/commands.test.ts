import { appendFileSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { logsCommand, serviceCommand, statusCommand, uninstallCommand } from "./commands";
import { saveConfig } from "./config";
import type { DockState } from "./service";
import { writeStatus } from "./status-file";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-commands-"));
  dirs.push(d);
  return d;
};
const lines = () => {
  const out: string[] = [];
  return { out, say: (t: string) => out.push(t) };
};
const pair = (dir: string) => saveConfig(dir, { serverUrl: "http://s:3000", dockId: "d1", dockToken: "t", name: "Hall" });
const state = (over: Partial<DockState> = {}): DockState => ({
  name: "Hall", serverUrl: "http://s:3000", version: 80, connected: true, adbReady: true, adb: { version: "1.0.41", source: "downloaded" },
  tablets: [{ serial: "ABC", model: "SM-X610", state: "device", batteryPercent: 80, charging: true }], lastReportAt: 9_000, reportError: null, ...over,
} as DockState);
const ok = (async () => new Response("ok")) as unknown as typeof fetch;
const down = (async () => { throw new Error("no route"); }) as unknown as typeof fetch;

describe("dock status", () => {
  it("says the Dock is not paired, and exits 2", async () => {
    const t = lines();
    expect(await statusCommand({ dataDir: tmp(), out: t.say, service: () => "not installed", fetchFn: ok })).toBe(2);
    expect(t.out.join("\n")).toContain("dock pair --server URL --code CODE");
  });

  it("shows a running, connected Dock with its tablets, and exits 0", async () => {
    const dir = tmp();
    pair(dir);
    writeStatus(dir, state(), 10_000, 77);
    const t = lines();
    const code = await statusCommand({ dataDir: dir, out: t.say, now: 12_000, alive: () => true, service: () => "running", fetchFn: ok });
    expect(code).toBe(0);
    const text = t.out.join("\n");
    expect(text).toContain("Hall");
    expect(text).toContain("http://s:3000 (answering)");
    expect(text).toContain("Service   running");
    expect(text).toContain("running (pid 77), connected to the Server");
    expect(text).toContain("1.0.41 (downloaded)");
    expect(text).toContain("SM-X610 (ABC)  80%+");
  });

  it("exits 1 when the Dock is running but not connected", async () => {
    const dir = tmp();
    pair(dir);
    writeStatus(dir, state({ connected: false, reportError: "timeout" }), 10_000, 77);
    const t = lines();
    expect(await statusCommand({ dataDir: dir, out: t.say, now: 12_000, alive: () => true, service: () => "running", fetchFn: down })).toBe(1);
    expect(t.out.join("\n")).toContain("not connected to the Server");
    expect(t.out.join("\n")).toContain("(not answering)");
  });

  it("exits 1 when nothing is running, and says how to start it", async () => {
    const dir = tmp();
    pair(dir);
    writeStatus(dir, state(), 1_000, 77); // Stale.
    const t = lines();
    expect(await statusCommand({ dataDir: dir, out: t.say, now: 999_000, alive: () => true, service: () => "stopped", fetchFn: ok })).toBe(1);
    expect(t.out.join("\n")).toContain("not running here (dock run, or dock start for the service)");
  });
});

describe("dock logs", () => {
  it("prints the last lines", async () => {
    const dir = tmp();
    writeFileSync(join(dir, "dock.log"), "a\nb\nc\nd\n");
    const t = lines();
    await logsCommand({ dataDir: dir, lines: 2, follow: false, out: t.say });
    expect(t.out).toEqual(["c", "d"]);
  });

  it("says when there is no log yet", async () => {
    const t = lines();
    await logsCommand({ dataDir: tmp(), lines: 5, follow: false, out: t.say });
    expect(t.out[0]).toContain("No log yet");
  });

  it("follows what is added until stopped", async () => {
    const dir = tmp();
    const file = join(dir, "dock.log");
    writeFileSync(file, "one\n");
    const t = lines();
    const stop = new AbortController();
    const done = logsCommand({ dataDir: dir, lines: 10, follow: true, out: t.say, signal: stop.signal });
    await new Promise((r) => setTimeout(r, 100));
    appendFileSync(file, "two\nthree\n");
    await new Promise((r) => setTimeout(r, 900));
    stop.abort();
    await done;
    expect(t.out).toEqual(["one", "two", "three"]);
  });
});

describe("start, stop, restart", () => {
  it("runs the action on an installed service", () => {
    const done: string[] = [];
    const t = lines();
    serviceCommand("restart", { state: () => "running", control: (a) => done.push(a), out: t.say });
    serviceCommand("stop", { state: () => "running", control: (a) => done.push(a), out: t.say });
    expect(done).toEqual(["restart", "stop"]);
  });

  it("does not start what is running or stop what is stopped", () => {
    const done: string[] = [];
    const t = lines();
    serviceCommand("start", { state: () => "running", control: (a) => done.push(a), out: t.say });
    serviceCommand("stop", { state: () => "stopped", control: (a) => done.push(a), out: t.say });
    expect(done).toEqual([]);
    expect(t.out.join(" ")).toContain("already");
  });

  it("says to install first, or that this is for Linux", () => {
    expect(() => serviceCommand("start", { state: () => "not installed" })).toThrow(/dock install/);
    expect(() => serviceCommand("start", { state: () => "unavailable" })).toThrow(/Linux with systemd/);
  });
});

describe("dock uninstall", () => {
  const base = (over: Partial<Parameters<typeof uninstallCommand>[0]> = {}) => {
    const calls: string[] = [];
    return {
      calls,
      o: { dataDir: "/d", yes: false, out: () => {}, interactive: true, ask: async () => true, scriptExists: () => true, unlink: () => calls.push("unlink"), runUninstaller: () => calls.push("uninstaller"), removeFiles: () => calls.push("removeFiles"), ...over },
    };
  };

  it("with a service: takes the launcher, then runs root's uninstaller, which says it is done", async () => {
    const said: string[] = [];
    const b = base({ out: (t) => said.push(t) });
    await uninstallCommand(b.o);
    expect(b.calls).toEqual(["unlink", "uninstaller"]);
    expect(said).toEqual([]);
  });

  it("with no service: deletes the files itself, and says so", async () => {
    const said: string[] = [];
    const b = base({ scriptExists: () => false, out: (t) => said.push(t) });
    await uninstallCommand(b.o);
    expect(b.calls).toEqual(["removeFiles"]);
    expect(said.join(" ")).toContain("is removed from this computer");
  });

  it("does nothing when the answer is no", async () => {
    const b = base({ ask: async () => false });
    await uninstallCommand(b.o);
    expect(b.calls).toEqual([]);
  });

  it("will not ask without a terminal, but --yes goes ahead", async () => {
    await expect(uninstallCommand(base({ interactive: false }).o)).rejects.toThrow(/--yes/);
    const b = base({ interactive: false, yes: true });
    await uninstallCommand(b.o);
    expect(b.calls).toEqual(["unlink", "uninstaller"]);
  });
});
