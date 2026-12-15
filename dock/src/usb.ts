// Finds Android devices on this computer's USB ports that the Dock's adb does not list. A tablet with USB debugging off
// shows up only as file transfer (MTP), and one that another adb server holds is invisible to the Dock's own, so on Linux
// the Dock reads the USB tree itself.
import { accessSync, constants, readdirSync, readFileSync } from "node:fs";

export interface UsbDevice {
  /** The USB serial, which for an Android device is also `ro.serialno`. */
  serial: string;
  name?: string;
  /** Whether it offers an adb interface (USB debugging is on). */
  adb: boolean;
  /** Its device node (`/dev/bus/usb/001/002`), a new one at each plug. */
  node?: string;
  /** Whether this user may open the node. When not, there is no USB permission and adb cannot use the device either. */
  openable?: boolean;
}

/** Lists the Android devices on USB, with whether each offers adb. Resolves to an empty list where it cannot look. */
export type UsbProbe = () => Promise<UsbDevice[]>;

const USB_ROOT = "/sys/bus/usb/devices";

/**
 * Phone and tablet makers, by USB vendor id, for a device that only offers file transfer (cameras do too). A device from
 * another maker is still taken when it calls itself Android, and any device that offers adb is taken whoever made it.
 */
const VENDORS = new Set(["04e8", "18d1", "22b8", "0bb4", "12d1", "2717", "22d9", "2a70", "054c", "0fce", "1004", "0b05", "2ae5", "1949", "0502", "0e79"]);

const read = (path: string): string | undefined => {
  try {
    return readFileSync(path, "utf8").trim();
  } catch {
    return undefined;
  }
};

const canOpen = (node: string): boolean => {
  try {
    accessSync(node, constants.R_OK | constants.W_OK);
    return true;
  } catch {
    return false;
  }
};

/** Reads the USB tree under `root` (the layout of /sys/bus/usb/devices). */
export function androidOnUsb(root = USB_ROOT, mayOpen: (node: string) => boolean = canOpen): UsbDevice[] {
  let entries: string[];
  try {
    entries = readdirSync(root);
  } catch {
    return [];
  }
  const out: UsbDevice[] = [];
  for (const entry of entries) {
    // Devices are named like `1-1`, `1-1.4`; their interfaces like `1-1:1.0`.
    if (!/^\d+-[\d.]+$/.test(entry)) continue;
    const dir = `${root}/${entry}`;
    const vendor = read(`${dir}/idVendor`)?.toLowerCase();
    const serial = read(`${dir}/serial`);
    if (!vendor || !serial) continue;
    let hasAdb = false;
    let hasTransfer = false;
    for (const name of readdirSync(dir)) {
      if (!name.startsWith(`${entry}:`)) continue;
      const cls = read(`${dir}/${name}/bInterfaceClass`);
      const sub = read(`${dir}/${name}/bInterfaceSubClass`);
      const proto = read(`${dir}/${name}/bInterfaceProtocol`);
      if (cls === "ff" && sub === "42" && proto === "01") hasAdb = true;
      // File transfer (MTP) or photo transfer (PTP): what an Android device offers when it shares files.
      if ((cls === "06" && sub === "01") || /^(MTP|PTP)\b/i.test(read(`${dir}/${name}/interface`) ?? "")) hasTransfer = true;
    }
    if (!hasAdb && !hasTransfer) continue;
    const product = read(`${dir}/product`);
    if (!hasAdb && !VENDORS.has(vendor) && !/android/i.test(product ?? "")) continue;
    const bus = read(`${dir}/busnum`);
    const dev = read(`${dir}/devnum`);
    const node = bus && dev ? `/dev/bus/usb/${bus.padStart(3, "0")}/${dev.padStart(3, "0")}` : undefined;
    out.push({ serial, ...(product && { name: product }), adb: hasAdb, ...(node && { node, openable: mayOpen(node) }) });
  }
  return out;
}

/** The probe the Dock uses: the USB tree on Linux, nothing elsewhere. */
export const probeUsb: UsbProbe = async () => (process.platform === "linux" ? androidOnUsb() : []);
