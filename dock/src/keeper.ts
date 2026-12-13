// Sees to it that the Guard may run where a maker stops apps in the background, using drivers (drivers.ts): after a
// setup or an update, when such a device is plugged in, so that one set up by an older Dock, or by hand, is put right
// too, and every few minutes while it stays, since the allowance can be taken away on the device. What the Dock cannot do itself becomes a notice on the device, which the panel, the Admin app
// and the terminal show.

import type { Driver, DriverContext } from "../drivers/types";
import type { Adb } from "./adb/types";
import type { DockNotice, DockTablet } from "./api";
import type { DriverSource } from "./drivers";
import { log } from "./log";
import { GUARD_PACKAGE } from "./provision";

/** The Guard's name in lists on the device (its `app_name`). */
const GUARD_LABEL = "Guard";
const STOPPED = "This device's maker stops the Guard in the background.";

export interface KeeperDeps {
  adb: Adb;
  source: DriverSource;
  setBusy(serial: string, text: string | null): void;
  setNotice(serial: string, notice: DockNotice | null): void;
  /** Waits; tests replace it so a wait costs nothing. */
  sleep?: (ms: number) => Promise<void>;
  now?: () => number;
}

export interface Outcome {
  /** What a person has to do, or null when there is nothing. */
  notice: DockNotice | null;
  /** The notice is only for someone to unlock the device. */
  locked: boolean;
}

/** How long after a look that left something to do before the next. */
const RETRY_MS = 10_000;
/** How long after a look that left nothing to do before the next. */
const RECHECK_MS = 5 * 60_000;
/**
 * How many times a device's screen is driven without success before the Dock only looks, per plug-in. One: the driver has
 * tried twice by then and left the screen for a person, and driving it again would pull it from under their finger.
 */
const MAX_FAILS = 1;

export class Keeper {
  private working = new Map<string, Promise<Outcome>>();
  private settled = new Map<string, number>();
  private waiting = new Map<string, { at: number; fails: number }>();
  /** Devices left with a notice: once the Guard may run on one, however that came about, it still has to be started. */
  private owed = new Set<string>();

  constructor(private readonly deps: KeeperDeps) {}

  private now = () => (this.deps.now ?? Date.now)();

  /**
   * Allows the Guard on one device if its maker stops it. With `drive` false it only looks. Asking twice at once runs
   * once: two must not tap one screen.
   */
  run(tablet: Pick<DockTablet, "serial" | "adbSerial">, step: (text: string) => void, drive = true): Promise<Outcome> {
    let going = this.working.get(tablet.serial);
    if (!going) {
      going = this.allow(tablet.adbSerial, step, drive, this.owed.has(tablet.serial)).then((outcome) => {
        if (outcome.notice) this.owed.add(tablet.serial);
        else this.owed.delete(tablet.serial);
        this.deps.setNotice(tablet.serial, outcome.notice);
        return outcome;
      }).finally(() => this.working.delete(tablet.serial));
      this.working.set(tablet.serial, going);
    }
    return going;
  }

  private async allow(serial: string, step: (text: string) => void, drive: boolean, owed: boolean): Promise<Outcome> {
    const { adb, source } = this.deps;
    const sleep = this.deps.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)));
    const ctx: DriverContext = { shell: (command, opts) => adb.shell(serial, command, opts), app: { package: GUARD_PACKAGE, label: GUARD_LABEL } };
    let outcome: Outcome = { notice: null, locked: false };
    let changed = false;
    for (const info of await source.list()) {
      if (!(await adb.shell(serial, info.detect.command)).out.includes(info.detect.includes)) continue;
      const say = (message: string, locked = false) => { outcome = { notice: { driver: info.id, message }, locked }; };
      let driver: Driver;
      try {
        driver = await source.load(info);
      } catch (e) {
        log(`Could not get the driver ${info.id}: ${e instanceof Error ? e.message : e}`);
        say(`${STOPPED} The Dock could not get its driver for this, so check by hand. ${info.manual}`);
        continue;
      }
      if (await driver.allowed(ctx)) continue;
      // Behind a PIN or pattern nothing can be tapped, and there is no use waking the screen to find that out.
      if (/deviceLocked=1/.test((await adb.shell(serial, "dumpsys trust")).out)) {
        say(`${STOPPED} Unlock the device while it is on the Dock and the Dock will allow it.`, true);
        continue;
      }
      if (drive) {
        step("Letting the Guard run in the background");
        await adb.shell(serial, "input keyevent KEYCODE_WAKEUP");
        await adb.shell(serial, "wm dismiss-keyguard");
        await driver.allow(ctx);
        await sleep(1_000);
        if (await driver.allowed(ctx)) {
          changed = true;
          continue;
        }
      }
      say(`${STOPPED} The Dock could not allow it and left that screen open on the device. ${info.manual}`);
    }
    // Allowed by hand since the last look counts too: nothing starts what was skipped by itself.
    if (changed || (owed && !outcome.notice)) await this.restartGuard(serial);
    return outcome;
  }

  /**
   * Starts what was skipped, which nothing does again by itself: Android gave up on the screenshot service until it is
   * switched off and on (other services stay as they are), and opening the Guard starts the rest.
   */
  private async restartGuard(serial: string): Promise<void> {
    const { adb } = this.deps;
    const setting = "secure enabled_accessibility_services";
    const enabled = (await adb.shell(serial, `settings get ${setting}`)).out.trim().split(":").filter((s) => s && s !== "null");
    const others = enabled.filter((s) => !s.startsWith(`${GUARD_PACKAGE}/`));
    if (others.length < enabled.length) {
      const put = (list: string[]) => adb.shell(serial, `settings put ${setting} '${list.join(":").replaceAll("'", "")}'`);
      if (others.length) await put(others);
      else await adb.shell(serial, `settings delete ${setting}`);
      await put(enabled);
    }
    await adb.shell(serial, `am start -W -n ${GUARD_PACKAGE}/.MainActivity`);
    await adb.shell(serial, "input keyevent KEYCODE_HOME");
    log(`Device ${serial}: the Guard may now run in the background.`);
  }

  /** After each scan: looks at every plugged-in device with the Guard that is due for a look. */
  async check(tablets: DockTablet[]): Promise<void> {
    const attached = new Set(tablets.map((t) => t.serial));
    for (const s of this.settled.keys()) if (!attached.has(s)) this.settled.delete(s);
    for (const s of this.waiting.keys()) {
      if (attached.has(s)) continue;
      this.waiting.delete(s);
      this.deps.setNotice(s, null);
    }
    for (const t of tablets) {
      if (t.state !== "device" || t.busy || !t.deviceOwner?.startsWith(`${GUARD_PACKAGE}/`) || this.now() < (this.settled.get(t.serial) ?? 0)) continue;
      const wait = this.waiting.get(t.serial);
      if (wait && this.now() < wait.at) continue;
      // Someone may allow it by hand, so a device that keeps refusing is still looked at, only no longer tapped.
      const drive = (wait?.fails ?? 0) < MAX_FAILS;
      let said = false;
      try {
        const { notice, locked } = await this.run(t, (text) => { said = true; this.deps.setBusy(t.serial, text); }, drive);
        if (!notice) {
          this.settled.set(t.serial, this.now() + RECHECK_MS);
          this.waiting.delete(t.serial);
        } else {
          if (!wait) log(`Device ${t.serial}: ${notice.message}`);
          // Waiting for someone to unlock is not a failed try.
          this.waiting.set(t.serial, { at: this.now() + RETRY_MS, fails: (wait?.fails ?? 0) + (locked ? 0 : 1) });
        }
      } catch (e) {
        log(`Device ${t.serial}: could not see whether the Guard may run: ${e instanceof Error ? e.message : e}`);
        this.waiting.set(t.serial, { at: this.now() + RETRY_MS, fails: (wait?.fails ?? 0) + 1 });
      } finally {
        if (said) this.deps.setBusy(t.serial, null);
      }
    }
  }
}
