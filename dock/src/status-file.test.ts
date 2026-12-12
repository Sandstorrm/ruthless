import { existsSync, mkdtempSync, rmSync, utimesSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import type { DockState } from "./service";
import { isRunning, readStatus, startStatusWriter, STATUS_STALE_MS, writeStatus } from "./status-file";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-status-"));
  dirs.push(d);
  return d;
};
const state = (over: Partial<DockState> = {}): DockState => ({
  name: "Hall", serverUrl: "http://s", version: 80, connected: true, adbReady: true, adb: { version: "1.0.41", source: "downloaded" },
  tablets: [{ serial: "ABC", state: "device" }], lastReportAt: 1000, reportError: null, ...over,
} as DockState);

describe("the status file", () => {
  it("is written and read back", () => {
    const dir = tmp();
    writeStatus(dir, state(), 5000, 42);
    expect(readStatus(dir)).toMatchObject({ pid: 42, at: 5000, name: "Hall", connected: true, tablets: [{ serial: "ABC" }], adb: { source: "downloaded" } });
  });

  it("is not there, or not readable, when no Dock has written it", () => {
    const dir = tmp();
    expect(readStatus(dir)).toBeNull();
    writeFileSync(join(dir, "status.json"), "{half");
    expect(readStatus(dir)).toBeNull();
  });

  it("counts as running only when fresh and its process exists", () => {
    const dir = tmp();
    writeStatus(dir, state(), 10_000, 42);
    const s = readStatus(dir);
    expect(isRunning(s, 10_000 + 5_000, () => true)).toBe(true);
    expect(isRunning(s, 10_000 + STATUS_STALE_MS + 1, () => true)).toBe(false);
    expect(isRunning(s, 10_000 + 5_000, () => false)).toBe(false);
    expect(isRunning(null, 0, () => true)).toBe(false);
  });

  it("is written at once, and removed when the writer is stopped", () => {
    const dir = tmp();
    const stop = startStatusWriter(dir, () => state());
    expect(readStatus(dir)?.pid).toBe(process.pid);
    stop();
    expect(existsSync(join(dir, "status.json"))).toBe(false);
  });

  it("does not need the folder to exist, and does not throw when it cannot write", () => {
    const dir = join(tmp(), "new");
    writeStatus(dir, state());
    expect(readStatus(dir)).not.toBeNull();
    const file = join(tmp(), "afile");
    writeFileSync(file, "x");
    utimesSync(file, new Date(), new Date());
    expect(() => writeStatus(join(file, "inside"), state())).not.toThrow();
  });
});
