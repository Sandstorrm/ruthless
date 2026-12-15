import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { androidOnUsb } from "./usb";

interface Iface { cls: string; sub: string; proto: string; name?: string }
const MTP: Iface = { cls: "06", sub: "01", proto: "01", name: "MTP" };
const ADB: Iface = { cls: "ff", sub: "42", proto: "01", name: "ADB Interface" };
const STORAGE: Iface = { cls: "08", sub: "06", proto: "50" };

let root: string;
beforeEach(() => void (root = mkdtempSync(join(tmpdir(), "usb-"))));
afterEach(() => rmSync(root, { recursive: true, force: true }));

/** One USB device in the layout of /sys/bus/usb/devices. */
function device(id: string, o: { vendor: string; serial?: string; product?: string; ifaces: Iface[] }) {
  const dir = join(root, id);
  mkdirSync(dir);
  writeFileSync(join(dir, "idVendor"), `${o.vendor}\n`);
  if (o.serial) writeFileSync(join(dir, "serial"), `${o.serial}\n`);
  if (o.product) writeFileSync(join(dir, "product"), `${o.product}\n`);
  o.ifaces.forEach((f, i) => {
    const idir = join(dir, `${id}:1.${i}`);
    mkdirSync(idir);
    writeFileSync(join(idir, "bInterfaceClass"), `${f.cls}\n`);
    writeFileSync(join(idir, "bInterfaceSubClass"), `${f.sub}\n`);
    writeFileSync(join(idir, "bInterfaceProtocol"), `${f.proto}\n`);
    if (f.name) writeFileSync(join(idir, "interface"), `${f.name}\n`);
  });
}

describe("androidOnUsb", () => {
  it("finds a tablet that only offers file transfer, as the SM-X610 does with USB debugging off", () => {
    device("1-1", { vendor: "04e8", serial: "RZ2Y700USB1", product: "SAMSUNG_Android", ifaces: [MTP, { cls: "02", sub: "02", proto: "01", name: "CDC Abstract Control Model (ACM)" }] });
    expect(androidOnUsb(root)).toEqual([{ serial: "RZ2Y700USB1", name: "SAMSUNG_Android", adb: false }]);
  });

  it("says when a device offers adb, which is how the tablet looks once debugging is on (charging mode has no file transfer)", () => {
    device("1-1", { vendor: "04e8", serial: "RZ2Y700USB1", product: "SAMSUNG_Android", ifaces: [ADB] });
    device("1-2", { vendor: "04e8", serial: "RZ2Y700TWO", product: "SAMSUNG_Android", ifaces: [MTP, ADB] });
    expect(androidOnUsb(root)).toEqual([
      { serial: "RZ2Y700USB1", name: "SAMSUNG_Android", adb: true },
      { serial: "RZ2Y700TWO", name: "SAMSUNG_Android", adb: true },
    ]);
  });

  it("skips other USB devices: storage from the same maker, hubs, a camera, and anything with no serial", () => {
    device("1-1", { vendor: "04e8", serial: "SSD1", product: "Portable SSD T5", ifaces: [STORAGE] });
    device("1-2", { vendor: "1d6b", ifaces: [{ cls: "09", sub: "00", proto: "00" }] });
    device("1-3", { vendor: "04a9", serial: "CAM1", product: "Canon Camera", ifaces: [{ cls: "06", sub: "01", proto: "01", name: "PTP" }] });
    device("1-4", { vendor: "04e8", ifaces: [MTP] });
    expect(androidOnUsb(root)).toEqual([]);
  });

  it("takes a device from an unlisted maker when it calls itself Android, and finds ones behind a hub", () => {
    device("1-1.4", { vendor: "1234", serial: "ODD1", product: "Generic_Android", ifaces: [MTP] });
    expect(androidOnUsb(root)).toEqual([{ serial: "ODD1", name: "Generic_Android", adb: false }]);
  });

  it("takes any device that offers adb, whoever made it, and says whether it may be opened", () => {
    device("3-3", { vendor: "1f3a", serial: "KB10096600405051", product: "KB1008", ifaces: [ADB] });
    writeFileSync(join(root, "3-3", "busnum"), "3\n");
    writeFileSync(join(root, "3-3", "devnum"), "12\n");
    const found = { serial: "KB10096600405051", name: "KB1008", adb: true, node: "/dev/bus/usb/003/012" };
    expect(androidOnUsb(root, () => false)).toEqual([{ ...found, openable: false }]);
    expect(androidOnUsb(root, (node) => node === found.node)).toEqual([{ ...found, openable: true }]);
  });

  it("finds nothing when there is no USB tree", () => {
    expect(androidOnUsb(join(root, "missing"))).toEqual([]);
  });
});
