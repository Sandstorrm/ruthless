// Finds the tablets attached to this computer and works out what to tell the Server about each.
import type { DockNotice, DockTablet } from "./api";
import { FACTS_SCRIPT, parseBattery, parseFacts, type TabletFacts } from "./adb/parse";
import type { Adb } from "./adb/types";
import type { UsbProbe } from "./usb";

/** Facts that change (battery, accounts) are read again this often; the rest of a scan only lists devices. */
const REFRESH_MS = 30_000;

interface Seen {
  facts: TabletFacts;
  at: number;
}

export class TabletScanner {
  private seen = new Map<string, Seen>();
  private busy = new Map<string, string>();
  private notices = new Map<string, DockNotice>();
  private latest: DockTablet[] = [];

  /**
   * `onBusyChange` runs when a tablet's busy text changes, so the Server can hear about progress at once. `usb` finds
   * Android devices on USB that adb does not list: USB debugging off, or another program holding the tablet.
   */
  constructor(
    private readonly adb: Adb,
    private readonly now: () => number = Date.now,
    private readonly onBusyChange: () => void = () => {},
    private readonly usb: UsbProbe = async () => [],
  ) {}

  /** The result of the latest scan. */
  get tablets(): DockTablet[] {
    return this.latest;
  }

  /** The tablet with this serial (the stable one, or adb's), from the latest scan. */
  find(serial: string): DockTablet | undefined {
    return this.latest.find((t) => t.serial === serial || t.adbSerial === serial);
  }

  /** Marks a tablet as being worked on (or not, with null). Takes effect in the next scan, and in `tablets` at once. */
  setBusy(serial: string, text: string | null): void {
    if (text === null) this.busy.delete(serial);
    else this.busy.set(serial, text);
    this.latest = this.latest.map((t) => (t.serial === serial ? withBusy(t, text) : t));
    this.onBusyChange();
  }

  /** What a person still has to do on a device (keeper.ts), or nothing with null. Kept across scans, and reported like `busy`. */
  setNotice(serial: string, notice: DockNotice | null): void {
    const had = this.notices.get(serial);
    if (had?.message === notice?.message && had?.driver === notice?.driver) return;
    if (notice) this.notices.set(serial, notice);
    else this.notices.delete(serial);
    this.latest = this.latest.map((t) => (t.serial === serial ? withNotice(t, notice) : t));
    this.onBusyChange();
  }

  private running: Promise<DockTablet[]> | null = null;
  private queued: Promise<DockTablet[]> | null = null;

  /**
   * Lists the devices and reads the facts of those that need it. `force` reads every tablet's facts again. Scans do not
   * overlap: one asked for while another runs waits for it and then runs, and any number asked for meanwhile share that one
   * (the running one may have looked before the change that prompted the request).
   */
  scan(force = false): Promise<DockTablet[]> {
    const start = () => {
      const p: Promise<DockTablet[]> = this.scanNow(force).finally(() => { if (this.running === p) this.running = null; });
      this.running = p;
      return p;
    };
    if (!this.running) return start();
    this.queued ??= this.running.catch(() => []).then(() => { this.queued = null; return start(); });
    return this.queued;
  }

  private async scanNow(force: boolean): Promise<DockTablet[]> {
    const devices = await this.adb.devices();
    const now = this.now();
    const out: DockTablet[] = [];
    const live = new Set<string>();
    for (const d of devices) {
      live.add(d.serial);
      if (d.state !== "device") {
        out.push({ serial: d.serial, adbSerial: d.serial, state: d.state });
        continue;
      }
      let seen = this.seen.get(d.serial);
      if (force || !seen || now - seen.at >= REFRESH_MS) {
        const r = await this.adb.shell(d.serial, FACTS_SCRIPT, { timeoutMs: 20_000 });
        // A failure keeps what was known; a tablet that stopped answering shows up as offline in the next listing.
        if (r.code === 0) seen = { facts: parseFacts(r.out), at: now };
        else if (!seen) {
          out.push({ serial: d.serial, adbSerial: d.serial, state: "offline" });
          continue;
        }
        this.seen.set(d.serial, seen!);
      } else {
        // The facts are only read in full every REFRESH_MS, but docking is the charger being plugged in or out, which the
        // Server and the panel should hear about at once. So the battery is read on every scan, a much smaller call.
        const r = await this.adb.shell(d.serial, "dumpsys battery", { timeoutMs: 8_000 });
        if (r.code === 0) {
          const battery = parseBattery(r.out);
          if (battery.charging !== undefined) seen = { ...seen, facts: { ...seen.facts, ...battery } };
          this.seen.set(d.serial, seen);
        }
      }
      const f = seen!.facts;
      const serial = f.serial || d.serial;
      const tablet: DockTablet = {
        serial, adbSerial: d.serial, state: "device",
        ...(f.name && { name: f.name }),
        ...(f.model && { model: f.model }),
        ...(f.androidVersion && { androidVersion: f.androidVersion }),
        ...(f.batteryPercent !== undefined && { batteryPercent: f.batteryPercent }),
        ...(f.charging !== undefined && { charging: f.charging }),
        ...(f.accounts !== undefined && { accounts: f.accounts }),
        ...(f.accountTypes?.length && { accountTypes: f.accountTypes }),
        ...(f.deviceOwner && { deviceOwner: f.deviceOwner }),
        guardInstalled: f.guardVersion !== undefined,
        ...(f.guardVersion !== undefined && { guardVersion: f.guardVersion }),
      };
      out.push(withNotice(withBusy(tablet, this.busy.get(serial) ?? null), this.notices.get(serial) ?? null));
    }
    for (const k of this.seen.keys()) if (!live.has(k)) this.seen.delete(k);
    // A device adb already lists (by either serial) is not one it is missing.
    const known = new Set(out.flatMap((t) => [t.serial, t.adbSerial]));
    for (const u of await this.usb().catch(() => [])) {
      if (!known.has(u.serial)) out.push({ serial: u.serial, adbSerial: u.serial, state: u.adb ? "adb_blocked" : "no_debugging" });
    }
    this.latest = out;
    return out;
  }
}

function withBusy(t: DockTablet, text: string | null): DockTablet {
  const { busy: _old, ...rest } = t;
  return text ? { ...rest, busy: text } : rest;
}

function withNotice(t: DockTablet, notice: DockNotice | null): DockTablet {
  const { notice: _old, ...rest } = t;
  return notice ? { ...rest, notice } : rest;
}
