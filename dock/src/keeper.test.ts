import { beforeEach, describe, expect, it } from "vitest";
import driver from "../drivers/allwinner-background/index";
import manifest from "../drivers/allwinner-background/driver.json";
import { FakeAdb, type FakeBackground } from "./adb/fake";
import type { DockNotice, DockTablet } from "./api";
import type { DriverSource } from "./drivers";
import { Keeper } from "./keeper";
import { GUARD_PACKAGE } from "./provision";

const info = { ...manifest, sha256: "a".repeat(64) };
const SERVICE = `${GUARD_PACKAGE}/${GUARD_PACKAGE}.ScreenshotService`;

let adb: FakeAdb;
let clock: number;
let busy: (string | null)[];
let notices: Map<string, DockNotice>;
let loads: number;
let broken: boolean;
let keeper: Keeper;
beforeEach(() => {
  adb = new FakeAdb();
  clock = 0;
  busy = [];
  notices = new Map();
  loads = 0;
  broken = false;
  const source: DriverSource = {
    list: async () => [info],
    load: async () => {
      loads++;
      if (broken) throw new Error("no");
      return driver;
    },
  };
  keeper = new Keeper({
    adb, source, sleep: async () => {}, now: () => clock,
    setBusy: (_serial, text) => busy.push(text),
    setNotice: (serial, notice) => { if (notice) notices.set(serial, notice); else notices.delete(serial); },
  });
});

const kb = (over: Partial<FakeBackground> = {}) => {
  const background: FakeBackground = { apps: [["Guard", GUARD_PACKAGE]], allowed: [], ...over };
  adb.tablets.push({ adbSerial: "kb", state: "device", background });
  return background;
};
const device = (over: Partial<DockTablet> = {}): DockTablet => ({ serial: "S1", adbSerial: "kb", state: "device", deviceOwner: `${GUARD_PACKAGE}/.GuardAdminReceiver`, ...over });
const sent = () => adb.calls.map((c) => c.replace(/^shell kb /, ""));
const woken = () => sent().filter((c) => c === "input keyevent KEYCODE_WAKEUP").length;

describe("Keeper", () => {
  it("fetches no driver and touches nothing on a device it is not for", async () => {
    adb.tablets.push({ adbSerial: "kb", state: "device" });
    await keeper.check([device()]);
    expect(loads).toBe(0);
    expect(sent()).toEqual(["dumpsys background whitelist"]);
    expect(notices.size).toBe(0);
  });

  it("allows the Guard when a device is plugged in, starts what was skipped, and looks again only after a while", async () => {
    const b = kb();
    adb.tablets[0].secure = { enabled_accessibility_services: `other/.Reader:${SERVICE}` };
    await keeper.check([device()]);
    expect(b.allowed).toEqual([GUARD_PACKAGE]);
    expect(busy).toEqual(["Letting the Guard run in the background", null]);
    expect(notices.size).toBe(0);
    // The screenshot service off and on again, other services left listed.
    expect(sent().filter((c) => c.startsWith("settings put secure"))).toEqual([
      "settings put secure enabled_accessibility_services 'other/.Reader'",
      `settings put secure enabled_accessibility_services 'other/.Reader:${SERVICE}'`,
    ]);
    expect(sent()).toContain(`am start -W -n ${GUARD_PACKAGE}/.MainActivity`);
    const calls = adb.calls.length;
    clock += 60_000;
    await keeper.check([device()]);
    expect(adb.calls).toHaveLength(calls);
    await keeper.check([]);
    await keeper.check([device()]);
    expect(adb.calls.length).toBeGreaterThan(calls);
  });

  it("puts it back when it was taken away on a device that stayed plugged in", async () => {
    const b = kb({ allowed: [GUARD_PACKAGE] });
    await keeper.check([device()]);
    b.allowed = [];
    clock += 4 * 60_000;
    await keeper.check([device()]);
    expect(b.allowed).toEqual([]);
    clock += 2 * 60_000;
    await keeper.check([device()]);
    expect(b.allowed).toEqual([GUARD_PACKAGE]);
  });

  it("says to unlock a locked device without touching it, and allows it once unlocked", async () => {
    const b = kb({ locked: true });
    for (let i = 0; i < 6; i++, clock += 60_000) await keeper.check([device()]);
    expect(woken()).toBe(0);
    expect(notices.get("S1")?.message).toMatch(/Unlock the device/);
    expect(notices.get("S1")?.driver).toBe("allwinner-background");
    b.locked = false;
    await keeper.check([device()]);
    expect(b.allowed).toEqual([GUARD_PACKAGE]);
    expect(notices.size).toBe(0);
  });

  it("drives a screen that refuses only once, leaves it up, says so, and starts the Guard when it was done by hand", async () => {
    const b = kb({ stuck: true });
    for (let i = 0; i < 6; i++, clock += 60_000) await keeper.check([device()]);
    expect(woken()).toBe(1);
    expect(b.at).not.toBeNull(); // The maker's screen is still open.
    expect(notices.get("S1")?.message).toBe(`This device's maker stops the Guard in the background. The Dock could not allow it and left that screen open on the device. ${manifest.manual}`);
    expect(sent()).not.toContain(`am start -W -n ${GUARD_PACKAGE}/.MainActivity`);
    b.allowed = [GUARD_PACKAGE]; // Someone tapped it.
    await keeper.check([device()]);
    expect(notices.size).toBe(0);
    expect(sent().slice(-2)).toEqual([`am start -W -n ${GUARD_PACKAGE}/.MainActivity`, "input keyevent KEYCODE_HOME"]);
  });

  it("says so when the driver cannot be had", async () => {
    kb();
    broken = true;
    await keeper.check([device()]);
    expect(notices.get("S1")?.message).toContain("could not get its driver");
    expect(notices.get("S1")?.message).toContain(manifest.manual);
  });

  it("drops the notice when the device is unplugged", async () => {
    kb({ locked: true });
    await keeper.check([device()]);
    await keeper.check([]);
    expect(notices.size).toBe(0);
  });

  it("leaves alone a busy device, one the Guard does not own, and one adb cannot use", async () => {
    kb();
    await keeper.check([device({ busy: "Updating the Guard" }), device({ serial: "S2", deviceOwner: undefined }), device({ serial: "S3", state: "unauthorized" })]);
    expect(adb.calls).toEqual([]);
  });

  it("drives the screen once when asked twice at the same time", async () => {
    kb();
    await Promise.all([keeper.run(device(), () => {}), keeper.run(device(), () => {})]);
    expect(woken()).toBe(1);
  });
});
