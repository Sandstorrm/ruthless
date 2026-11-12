import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { parseAccounts, parseBattery, parseDevices, parseDeviceOwner, parseFacts } from "./parse";

const fixture = (name: string) => readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8");

describe("parseDevices", () => {
  it("reads usb and wireless devices in every state, and skips the rest", () => {
    const text = [
      "* daemon not running; starting now at tcp:5038",
      "* daemon started successfully",
      "List of devices attached",
      "R5CX1234567            device usb:1-2 product:gts9fe model:SM_X610 device:gts9fe transport_id:1",
      "10.0.0.25:43183        offline",
      "ABCDEF                 unauthorized usb:1-3 transport_id:2",
      "XYZ                    no permissions (user in plugdev group; are your udev rules wrong?); see [http://developer.android.com/tools/device.html]",
      "SIDE                   sideload",
      "",
    ].join("\n");
    expect(parseDevices(text)).toEqual([
      { serial: "R5CX1234567", state: "device" },
      { serial: "10.0.0.25:43183", state: "offline" },
      { serial: "ABCDEF", state: "unauthorized" },
    ]);
  });

  it("reads an empty list", () => {
    expect(parseDevices("List of devices attached\n\n")).toEqual([]);
  });
});

describe("tablet facts (real output from an SM-X610 on Android 16)", () => {
  it("reads a tablet that already has the Guard as Device Owner", () => {
    expect(parseFacts(fixture("tablet-with-guard.txt"))).toEqual({
      serial: "RZ2Y700TEST", model: "SM-X610", androidVersion: "16", batteryPercent: 33, charging: false, accounts: 0,
      deviceOwner: "me.sandstorm.ruthless.guard/me.sandstorm.ruthless.guard.GuardAdminReceiver", guardVersion: 21,
    });
  });

  it("reads a tablet with an account, no Device Owner and no Guard, on a charger", () => {
    const f = parseFacts(fixture("fresh-tablet.txt"));
    expect(f).toEqual({ serial: "RZ2Y700FRESH", model: "SM-X610", androidVersion: "16", batteryPercent: 91, charging: true, accounts: 1 });
    expect(f.deviceOwner).toBeUndefined();
  });

  it("is not fooled by 'Device Owner Type' or by admins that are not the owner", () => {
    expect(parseDeviceOwner("  Device Owner Type: 0\n  Enabled Device Admins (User 0):\n    admin=ComponentInfo{a/b}\n")).toBeUndefined();
  });

  it("falls back to the package line when there is no admin line", () => {
    expect(parseDeviceOwner("  Device Owner: \n    package=com.example.mdm\n")).toBe("com.example.mdm");
  });

  it("adds up accounts over users, and says nothing when the output is not recognised", () => {
    expect(parseAccounts("User UserInfo{0:A}:\n  Accounts: 2\nUser UserInfo{10:B}:\n  Accounts: 1\n")).toBe(3);
    expect(parseAccounts("Permission Denial")).toBeUndefined();
  });

  it("is charging on any power source", () => {
    expect(parseBattery("  AC powered: false\n  Wireless powered: true\n  level: 5\n")).toEqual({ batteryPercent: 5, charging: true });
    expect(parseBattery("nothing")).toEqual({});
  });
});
