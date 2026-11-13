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
      serial: "RZ2Y700TEST", adbSerial: "10.0.0.25:43183", state: "device", name: "Anna", model: "SM-X610", androidVersion: "16", batteryPercent: 33, charging: false, accounts: 0,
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

  it("reports an Android device that adb cannot see: debugging off, or held by another adb server, unless adb lists it too", async () => {
    const adb = new FakeAdb();
    const usb = async () => [{ serial: "RZ2Y700TEST", adb: false }, { serial: "RZ2Y700NODEBUG", adb: false }, { serial: "RZ2Y700HELD", adb: true }];
    expect(await new TabletScanner(adb, Date.now, () => {}, usb).scan()).toEqual([
      { serial: "RZ2Y700TEST", adbSerial: "RZ2Y700TEST", state: "no_debugging" },
      { serial: "RZ2Y700NODEBUG", adbSerial: "RZ2Y700NODEBUG", state: "no_debugging" },
      { serial: "RZ2Y700HELD", adbSerial: "RZ2Y700HELD", state: "adb_blocked" },
    ]);
    // Over wireless debugging adb names it host:port, but its facts carry the hardware serial.
    adb.tablets.push({ adbSerial: "10.0.0.25:43183", state: "device", facts: fixture("tablet-with-guard.txt") });
    const scanned = await new TabletScanner(adb, Date.now, () => {}, usb).scan();
    expect(scanned.map((t) => [t.serial, t.state])).toEqual([["RZ2Y700TEST", "device"], ["RZ2Y700NODEBUG", "no_debugging"], ["RZ2Y700HELD", "adb_blocked"]]);
  });

  it("carries on when the USB probe fails", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "U1", state: "unauthorized" });
    const scanner = new TabletScanner(adb, Date.now, () => {}, async () => { throw new Error("no sysfs"); });
    expect(await scanner.scan()).toHaveLength(1);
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

  it("sees the charger go in and out on the very next scan, without waiting for the facts to get old", async () => {
    const adb = new FakeAdb();
    const battery = (level: number, usb: boolean) => `Current Battery Service state:\n  AC powered: false\n  USB powered: ${usb}\n  Wireless powered: false\n  Dock powered: false\n  level: ${level}\n`;
    const tablet = { adbSerial: "usb-1", state: "device" as const, facts: fixture("tablet-with-guard.txt"), replies: { "dumpsys battery": battery(33, false) } };
    adb.tablets.push(tablet);
    let now = 1_000;
    const scanner = new TabletScanner(adb, () => now);
    expect((await scanner.scan())[0]).toMatchObject({ charging: false, batteryPercent: 33 });
    now += 3_000; // Far less than the time after which the facts are read again in full.
    tablet.replies = { "dumpsys battery": battery(34, true) };
    expect((await scanner.scan())[0]).toMatchObject({ charging: true, batteryPercent: 34 });
    now += 3_000;
    tablet.replies = { "dumpsys battery": battery(34, false) };
    expect((await scanner.scan())[0]).toMatchObject({ charging: false });
    expect(adb.calls.filter((c) => c.includes("##serial"))).toHaveLength(1); // The full facts were read once.
  });

  it("keeps what it knew when the battery read gives nothing", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "dumpsys battery": "" } });
    const scanner = new TabletScanner(adb, () => 1_000);
    await scanner.scan();
    expect((await scanner.scan())[0]).toMatchObject({ charging: false, batteryPercent: 33 });
  });

  it("does not run scans on top of each other: one asked for while another runs waits, and those asked for meanwhile share one", async () => {
    const adb = new FakeAdb();
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt") });
    let listings = 0, open = 0, overlapped = false;
    const devices = adb.devices.bind(adb);
    adb.devices = async () => {
      listings++;
      if (++open > 1) overlapped = true;
      await new Promise((r) => setTimeout(r, 20));
      open--;
      return devices();
    };
    const scanner = new TabletScanner(adb);
    const first = scanner.scan();
    const rest = [scanner.scan(), scanner.scan(), scanner.scan()];
    await Promise.all([first, ...rest]);
    expect(overlapped).toBe(false);
    expect(listings).toBe(2); // The one running, and one after it for everyone who asked meanwhile.
    expect(rest[0]).toBe(rest[2]);
    await scanner.scan(); // And it is ready for the next.
    expect(listings).toBe(3);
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
