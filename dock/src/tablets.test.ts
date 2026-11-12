import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { FakeAdb } from "./adb/fake";
import { TabletScanner } from "./tablets";

const fixture = (name: string) => readFileSync(new URL(`./adb/fixtures/${name}`, import.meta.url), "utf8");

describe("TabletScanner", () => {
  it("reports a tablet with its facts, under its hardware serial", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "10.0.0.25:43183", state: "device", facts: fixture("tablet-with-guard.txt") });
    const [t] = await new TabletScanner(adb).scan();
    expect(t).toEqual({
      serial: "RZ2Y700TEST", adbSerial: "10.0.0.25:43183", state: "device", model: "SM-X610", androidVersion: "16", batteryPercent: 33, charging: false, accounts: 0,
      deviceOwner: "me.sandstorm.ruthless.guard/me.sandstorm.ruthless.guard.GuardAdminReceiver", guardInstalled: true, guardVersion: 21,
    });
  });

  it("reports a tablet that waits for Allow, or is offline, by its adb serial alone", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "U1", state: "unauthorized" }, { adbSerial: "O1", state: "offline" });
    expect(await new TabletScanner(adb).scan()).toEqual([
      { serial: "U1", adbSerial: "U1", state: "unauthorized" },
      { serial: "O1", adbSerial: "O1", state: "offline" },
    ]);
  });

  it("reads facts again only when they are old, or when forced", async () => {
    const adb = new FakeAdb();
    let now = 0;
    adb.tablets.push({ adbSerial: "A", state: "device", facts: fixture("fresh-tablet.txt") });
    const s = new TabletScanner(adb, () => now);
    const reads = () => adb.calls.filter((c) => c.includes("##serial")).length;
    await s.scan();
    await s.scan();
    expect(reads()).toBe(1);
    now = 31_000;
    await s.scan();
    expect(reads()).toBe(2);
    await s.scan(true);
    expect(reads()).toBe(3);
  });

  it("shows what a tablet is busy with, and clears it", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "A", state: "device", facts: fixture("fresh-tablet.txt") });
    const s = new TabletScanner(adb);
    await s.scan();
    s.setBusy("RZ2Y700FRESH", "Installing the Guard");
    expect(s.tablets[0].busy).toBe("Installing the Guard");
    expect((await s.scan())[0].busy).toBe("Installing the Guard");
    s.setBusy("RZ2Y700FRESH", null);
    expect(s.tablets[0].busy).toBeUndefined();
  });

  it("finds a tablet by either serial", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("fresh-tablet.txt") });
    const s = new TabletScanner(adb);
    await s.scan();
    expect(s.find("RZ2Y700FRESH")?.adbSerial).toBe("usb-1");
    expect(s.find("usb-1")?.serial).toBe("RZ2Y700FRESH");
    expect(s.find("nope")).toBeUndefined();
  });
});
