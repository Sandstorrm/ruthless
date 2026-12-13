// Setting up a tablet (spec: Provisioning > Setup flow, steps 2 to 4): check it, install the Guard, make it Device
// Owner, hand it its pairing token. The Server has already made the token and chosen the User.
import { createHash } from "node:crypto";
import { createWriteStream, existsSync, mkdirSync, renameSync, rmSync } from "node:fs";
import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import type { DockTablet, InstallGuardParams, PairTabletParams, RotateTokenParams, SetupTabletParams, TuneGuardParams, TypeEmailParams, TypePasswordParams, UninstallGuardParams, UpdateGuardAdbParams } from "./api";
import { parseDeviceOwner } from "./adb/parse";
import type { Keeper } from "./keeper";
import type { Adb } from "./adb/types";
import type { TabletScanner } from "./tablets";
import { log } from "./log";

export const GUARD_PACKAGE = "me.sandstorm.ruthless.guard";
const ADMIN_COMPONENT = `${GUARD_PACKAGE}/.GuardAdminReceiver`;

/** A setup that stopped, with the reason in words for the panel. */
export class SetupFailed extends Error {}

export interface ProvisionDeps {
  adb: Adb;
  scanner: TabletScanner;
  dataDir: string;
  fetchFile?: typeof fetch;
  /** Waits; tests replace it so a wait costs nothing. */
  sleep?: (ms: number) => Promise<void>;
  /** When given, what a command could not set is added here, for the Server to log. */
  problems?: string[];
  /** Lets the Guard run where the maker stops apps in the background. */
  keeper?: Pick<Keeper, "run">;
}

/**
 * How long `uninstall_guard` waits for the Guard to give up Device Owner, and how often it looks. A Guard with no live
 * connection only hears the removal at its next sync, which is every 5 minutes.
 */
const OWNER_WAIT_MS = 6 * 60_000;
const OWNER_POLL_MS = 2_000;
/**
 * Android clears Device Owner and, a second or two later, the device admin; until then it refuses the uninstall with
 * this. So `uninstall_guard` tries again for a little while.
 */
const ADMIN_REFUSAL = /DELETE_FAILED_DEVICE_POLICY_MANAGER/;
const UNINSTALL_TRIES = 15;

/** For the tablet's shell: one word in single quotes. */
export const q = (s: string) => `'${s.replaceAll("'", `'\\''`)}'`;

/** Downloads the Guard APK into the Dock's folder, or reuses the copy it already has when the checksum matches. */
export async function fetchApk(deps: ProvisionDeps, url: string, sha256: string): Promise<string> {
  const dir = join(deps.dataDir, "apk");
  mkdirSync(dir, { recursive: true });
  const file = join(dir, `ruthless-guard-${sha256.slice(0, 12)}.apk`);
  if (existsSync(file) && (await hashFile(file)) === sha256) return file;
  const res = await (deps.fetchFile ?? fetch)(url, { signal: AbortSignal.timeout(10 * 60_000) }).catch((e: unknown) => {
    throw new SetupFailed(`Could not download the Guard from the Server: ${e instanceof Error ? e.message : e}`);
  });
  if (!res.ok || !res.body) throw new SetupFailed(`The Server answered ${res.status} for the Guard download.`);
  const part = `${file}.part`;
  const hash = createHash("sha256");
  await pipeline(Readable.fromWeb(res.body as never), async function* (chunks: AsyncIterable<Buffer>) {
    for await (const c of chunks) {
      hash.update(c);
      yield c;
    }
  }, createWriteStream(part));
  if (hash.digest("hex") !== sha256) {
    rmSync(part, { force: true });
    throw new SetupFailed("The Guard download does not match the checksum the Server gave. Nothing was installed.");
  }
  renameSync(part, file);
  return file;
}

async function hashFile(file: string): Promise<string> {
  return createHash("sha256").update(await readFile(file)).digest("hex");
}

type Step = (text: string) => void;

/** Runs `work` with progress shown on the tablet, and clears it afterwards, however it ends. */
async function withProgress<T>(deps: ProvisionDeps, serial: string, work: (step: Step) => Promise<T>): Promise<T> {
  const step: Step = (text) => {
    log(`Device ${serial}: ${text}`);
    deps.scanner.setBusy(serial, text);
  };
  try {
    return await work(step);
  } finally {
    deps.scanner.setBusy(serial, null);
    await deps.scanner.scan(true).catch(() => {});
  }
}

/** Looks at the tablet again (what the panel showed may be out of date) and returns it, or says why it cannot be used. */
async function freshTablet(deps: ProvisionDeps, serial: string, step: Step): Promise<DockTablet> {
  step("Checking the device");
  await deps.scanner.scan(true);
  const tablet = deps.scanner.find(serial);
  if (!tablet) throw new SetupFailed("The device is not attached to this Dock any more.");
  if (tablet.state === "unauthorized") throw new SetupFailed("The device is waiting for you to allow USB debugging on its screen.");
  if (tablet.state === "no_debugging") throw new SetupFailed("USB debugging is off on the device. Turn it on in Developer options.");
  if (tablet.state === "adb_blocked") throw new SetupFailed("This Dock's adb cannot see the device. Another adb server on this computer may hold it: run adb kill-server, then unplug and plug in the device again.");
  if (tablet.state !== "device") throw new SetupFailed("The device is not answering. Unplug it and plug it in again.");
  return tablet;
}

const isGuardOwner = (t: DockTablet) => !!t.deviceOwner?.startsWith(`${GUARD_PACKAGE}/`);

/**
 * Keeps the Guard out of Doze and background limits (spec: Staying alive on One UI). The Guard cannot do this to itself
 * without a dialog on the tablet; the shell can. Three switches: the Doze whitelist, and the two appops that Android's
 * "Unrestricted" battery mode sets. Returns a sentence when the Doze whitelist did not take (One UI's own
 * "never sleeping apps" list has no command, so that stays a manual step), and nothing when it did.
 */
async function exemptFromBattery(deps: ProvisionDeps, serial: string, step: Step): Promise<string | null> {
  step("Exempting the Guard from battery optimization");
  const { adb } = deps;
  await adb.shell(serial, `cmd deviceidle whitelist +${GUARD_PACKAGE}`);
  await adb.shell(serial, `appops set ${GUARD_PACKAGE} RUN_ANY_IN_BACKGROUND allow`);
  await adb.shell(serial, `appops set ${GUARD_PACKAGE} RUN_IN_BACKGROUND allow`);
  const listed = await adb.shell(serial, "cmd deviceidle whitelist");
  if (listed.out.includes(`,${GUARD_PACKAGE},`)) return null;
  log(`Device ${serial}: the Guard is not on the Doze whitelist after asking.`);
  return "The Guard is not on the device's battery whitelist; add it under battery settings.";
}

/** Usage access, which the time limits and the usage log count from. Only the shell can give it. Returns a sentence when it did not take. */
async function allowUsage(deps: ProvisionDeps, serial: string, step: Step): Promise<string | null> {
  step("Granting usage access");
  await deps.adb.shell(serial, `appops set ${GUARD_PACKAGE} GET_USAGE_STATS allow`);
  if (/\ballow\b/.test((await deps.adb.shell(serial, `appops get ${GUARD_PACKAGE} GET_USAGE_STATS`)).out)) return null;
  log(`Device ${serial}: usage access is not allowed after asking.`);
  return "Usage access is not granted, so time limits and usage history will not work.";
}

/** Lets the Guard run where the maker stops it (keeper.ts). Returns what a person still has to do; never fails the command. */
async function allowWithMaker(deps: ProvisionDeps, tablet: DockTablet, step: Step): Promise<string | null> {
  try {
    return (await deps.keeper?.run(tablet, step))?.notice?.message ?? null;
  } catch (e) {
    log(`Device ${tablet.serial}: could not see whether the Guard may run: ${e instanceof Error ? e.message : e}`);
    return null;
  }
}

const SCREENSHOT_SERVICE = `${GUARD_PACKAGE}/${GUARD_PACKAGE}.ScreenshotService`;

/**
 * Lets the Guard take screenshots (spec: Features > Live tools). Device Owner cannot turn an accessibility service on
 * for itself (Android refuses it the permission, tried on the SM-X610), but the shell can: it grants the Guard
 * WRITE_SECURE_SETTINGS, so the Guard can switch the service back on if it is ever turned off, and adds the service to
 * the enabled list now. Safe to repeat. Returns a sentence when the service is still not listed afterwards.
 */
async function allowScreenshots(deps: ProvisionDeps, serial: string, step: Step): Promise<string | null> {
  step("Allowing screenshots");
  const { adb } = deps;
  await adb.shell(serial, `pm grant ${GUARD_PACKAGE} android.permission.WRITE_SECURE_SETTINGS`);
  const read = async () => {
    const out = (await adb.shell(serial, "settings get secure enabled_accessibility_services")).out.trim();
    return out === "" || out === "null" ? [] : out.split(":");
  };
  const enabled = await read();
  if (!enabled.includes(SCREENSHOT_SERVICE)) {
    await adb.shell(serial, `settings put secure enabled_accessibility_services ${q([...enabled, SCREENSHOT_SERVICE].join(":"))}`);
    await adb.shell(serial, "settings put secure accessibility_enabled 1");
    if (!(await read()).includes(SCREENSHOT_SERVICE)) {
      log(`Device ${serial}: the screenshot service is not enabled after asking.`);
      return "Screenshots are not switched on; turn on the Guard under Accessibility in the device's settings.";
    }
  }
  return null;
}

/**
 * The display the tablets are kept at (asked for by the user 2026-11-14): dark mode on, the edge panels off, the
 * taskbar off, and swipe gestures instead of the navigation buttons. The Guard cannot do any of these for itself: a
 * plain settings write does not switch dark mode or the navigation overlay (tried on the SM-X610), and only the shell
 * may use `cmd uimode` and `cmd overlay`. Each is read first and only changed when it is not already right, so a tablet
 * that is already set is left alone and nothing flickers.
 */
export const DISPLAY_SETTINGS: { what: string; read: string; ok: (out: string) => boolean; apply: string; samsungOnly?: boolean }[] = [
  { what: "dark mode", read: "cmd uimode night", ok: (o) => /Night mode: yes/.test(o), apply: "cmd uimode night yes" },
  { what: "swipe gestures", read: "settings get secure navigation_mode", ok: (o) => o.trim() === "2", apply: "cmd overlay enable-exclusive --user 0 com.android.internal.systemui.navbar.gestural" },
  { what: "edge panels off", read: "settings get secure edge_enable", ok: (o) => o.trim() === "0", apply: "settings put secure edge_enable 0", samsungOnly: true },
  { what: "taskbar off", read: "settings get global task_bar", ok: (o) => o.trim() === "0", apply: "settings put global task_bar 0", samsungOnly: true },
];

/** How long a setting is given to take before it counts as refused: the navigation overlay is applied after the command returns. */
const SETTLE_MS = 1_500;

/** Sets the display as above. Returns a sentence for what the tablet would not take, and nothing when all of it is right. */
async function setDisplay(deps: ProvisionDeps, serial: string, step: Step): Promise<string | null> {
  const { adb } = deps;
  const sleep = deps.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)));
  const failed: string[] = [];
  let announced = false;
  let samsung: boolean | undefined;
  for (const d of DISPLAY_SETTINGS) {
    if (d.ok((await adb.shell(serial, d.read)).out)) continue;
    // Another maker's device has no edge panels or taskbar setting of this kind: nothing to set, and nothing to report.
    if (d.samsungOnly && !(samsung ??= /samsung/i.test((await adb.shell(serial, "getprop ro.product.manufacturer")).out))) continue;
    if (!announced) step("Setting the display");
    announced = true;
    await adb.shell(serial, d.apply);
    if (d.ok((await adb.shell(serial, d.read)).out)) continue;
    await sleep(SETTLE_MS);
    if (!d.ok((await adb.shell(serial, d.read)).out)) {
      log(`Device ${serial}: ${d.what} is not set after asking.`);
      failed.push(d.what);
    }
  }
  return failed.length ? `The device would not set: ${failed.join(", ")}.` : null;
}

/** The display is housekeeping: whatever goes wrong with it is logged and never fails the setup or the rotation it rides on. */
const setDisplayQuietly = (deps: ProvisionDeps, serial: string, step: Step) =>
  setDisplay(deps, serial, step).catch((e) => {
    log(`Device ${serial}: could not set the display: ${e instanceof Error ? e.message : e}`);
    return null;
  });

/** Joins the sentences a setup has to report after its main result, and keeps them apart too for the device's log. */
function withNotes(deps: ProvisionDeps, result: string, notes: (string | null)[]): string {
  const said = notes.filter((n): n is string => !!n);
  deps.problems?.push(...said);
  return [result, ...said].join(" ");
}

async function install(deps: ProvisionDeps, p: InstallGuardParams, step: Step): Promise<(string | null)[]> {
  const { adb } = deps;
  const tablet = await freshTablet(deps, p.serial, step);
  if (tablet.deviceOwner) throw new SetupFailed(isGuardOwner(tablet) ? "The Guard is already Device Owner on this device." : `Another app is already Device Owner (${tablet.deviceOwner}). A factory reset is needed.`);
  if ((tablet.accounts ?? 0) > 0) throw new SetupFailed(`This device has ${tablet.accounts} account${tablet.accounts === 1 ? "" : "s"} signed in. Remove them (or factory reset) first; Android will not allow a Device Owner while there are accounts.`);
  const serial = tablet.adbSerial;

  step("Downloading the Guard");
  const apk = await fetchApk(deps, p.apkUrl, p.apkSha256);

  step("Installing the Guard");
  await adb.install(serial, apk);

  step("Making the Guard Device Owner");
  const owner = await adb.shell(serial, `dpm set-device-owner ${ADMIN_COMPONENT}`);
  if (!/\bSuccess\b/.test(owner.out)) throw new SetupFailed(`Android would not make the Guard Device Owner: ${firstLine(owner.out) || "no answer"}`);

  return [await allowUsage(deps, serial, step), await exemptFromBattery(deps, serial, step), await allowWithMaker(deps, tablet, step), await allowScreenshots(deps, serial, step)];
}

/**
 * What the Guard also gets, besides the address and the token: every address in the order to try them (one string, with a space between,
 * since an address has none) and the Server's public key, which it pins. A Server that has neither leaves both out.
 */
export function identityExtras(p: { serverUrls?: string[]; serverKey?: string }): string {
  return `${p.serverUrls && p.serverUrls.length > 1 ? ` --es servers ${q(p.serverUrls.join(" "))}` : ""}${p.serverKey ? ` --es key ${q(p.serverKey)}` : ""}`;
}

async function pair(deps: ProvisionDeps, p: PairTabletParams, step: Step, checked?: DockTablet): Promise<string> {
  const tablet = checked ?? await freshTablet(deps, p.serial, step);
  if (checked === undefined && !isGuardOwner(tablet)) throw new SetupFailed("The Guard is not Device Owner on this device yet. Install it first.");
  step("Pairing the Guard with the Server");
  const sent = await deps.adb.shell(tablet.adbSerial,
    `am broadcast -n ${GUARD_PACKAGE}/.ProvisionReceiver -a ${GUARD_PACKAGE}.PROVISION --es server ${q(p.serverUrl)} --es token ${q(p.pairingToken)}${identityExtras(p)}${p.force ? " --ez force true" : ""}`,
    { timeoutMs: 90_000 });
  const result = /data="([^"]*)"/.exec(sent.out)?.[1] ?? "";
  if (!result.startsWith("OK")) throw new SetupFailed(`The Guard did not pair: ${result || firstLine(sent.out) || "no answer"}`);
  return result;
}

/** Installs the Guard and makes it Device Owner, without pairing it. Returns the sentence the Server keeps as the result. */
export function installGuard(deps: ProvisionDeps, p: InstallGuardParams): Promise<string> {
  return withProgress(deps, p.serial, async (step) => {
    return withNotes(deps, "Guard installed and Device Owner.", await install(deps, p, step));
  });
}

/**
 * The nightly rotation: hands the Guard a new device token and the Server's current address over ADB. The Guard tries
 * them against the Server first and keeps them only if the Server accepts, so a bad hand-over changes nothing.
 * Returns the Guard's own answer.
 */
export function rotateToken(deps: ProvisionDeps, p: RotateTokenParams): Promise<string> {
  return withProgress(deps, p.serial, async (step) => {
    const tablet = await freshTablet(deps, p.serial, step);
    if (!isGuardOwner(tablet)) throw new SetupFailed("The Guard is not Device Owner on this device.");
    // Before the Guard is told anything: a maker that stops it would swallow its own signal to reconnect.
    await allowWithMaker(deps, tablet, step);
    step("Giving the Guard a new token");
    const sent = await deps.adb.shell(tablet.adbSerial,
      `am broadcast -n ${GUARD_PACKAGE}/.ProvisionReceiver -a ${GUARD_PACKAGE}.ROTATE --es server ${q(p.serverUrl)} --es token ${q(p.deviceToken)}${identityExtras(p)}`,
      { timeoutMs: 90_000 });
    const result = /data="([^"]*)"/.exec(sent.out)?.[1] ?? "";
    if (!result.startsWith("OK")) throw new SetupFailed(`The Guard did not take the new token: ${result || firstLine(sent.out) || "no answer"}`);
    // Tablets set up before screenshots existed get the service here, while they are docked. The answer stays the Guard's own.
    await allowScreenshots(deps, tablet.adbSerial, step).catch((e) => log(`Device ${p.serial}: ${e instanceof Error ? e.message : e}`));
    await setDisplayQuietly(deps, tablet.adbSerial, step); // Kept right every night while docked. The answer stays the Guard's own.
    return result;
  });
}

/**
 * The fallback for a docked tablet whose Guard did not update itself: installs the Server's APK over the old Guard with
 * `adb install -r`. A docked tablet allows installs, so Block installs does not stop it. The Guard keeps Device Owner and
 * restarts itself when it is replaced. Returns the sentence the Server keeps as the result.
 */
export function updateGuard(deps: ProvisionDeps, p: UpdateGuardAdbParams): Promise<string> {
  return withProgress(deps, p.serial, async (step) => {
    const tablet = await freshTablet(deps, p.serial, step);
    if (!isGuardOwner(tablet)) throw new SetupFailed("The Guard is not Device Owner on this device, so there is nothing to update.");
    if (tablet.guardVersion !== undefined && tablet.guardVersion >= p.version) return `The Guard is already on version ${tablet.guardVersion}.`;
    step("Downloading the Guard");
    const apk = await fetchApk(deps, p.apkUrl, p.apkSha256);
    step("Updating the Guard");
    await deps.adb.install(tablet.adbSerial, apk);
    return withNotes(deps, `Guard updated to version ${p.version}.`, [await allowWithMaker(deps, tablet, step), await allowScreenshots(deps, tablet.adbSerial, step), await setDisplayQuietly(deps, tablet.adbSerial, step)]);
  });
}

/** Pairs a tablet that already has the Guard as Device Owner. Returns the Guard's own answer. */
/** For a device paired without a Dock: what a Dock gives one it sets up that only ADB can. Safe to repeat. */
export function tuneGuard(deps: ProvisionDeps, p: TuneGuardParams): Promise<string> {
  return withProgress(deps, p.serial, async (step) => {
    const tablet = await freshTablet(deps, p.serial, step);
    if (!isGuardOwner(tablet)) throw new SetupFailed("The Guard is not Device Owner on this device.");
    const serial = tablet.adbSerial;
    return withNotes(deps, "The Guard has what it needs.", [await allowUsage(deps, serial, step), await exemptFromBattery(deps, serial, step), await allowWithMaker(deps, tablet, step), await allowScreenshots(deps, serial, step), await setDisplayQuietly(deps, serial, step)]);
  });
}

export function pairTablet(deps: ProvisionDeps, p: PairTabletParams): Promise<string> {
  return withProgress(deps, p.serial, async (step) => {
    const checked = await freshTablet(deps, p.serial, step);
    if (!isGuardOwner(checked)) throw new SetupFailed("The Guard is not Device Owner on this device yet. Install it first.");
    // Before pairing: a Guard paired again tells its running service to move to the new Server, and a maker that stops
    // the Guard swallows that, leaving the live connection on the old one.
    const blocked = await allowWithMaker(deps, checked, step);
    const result = await pair(deps, p, step, checked);
    // A Guard set up by hand, or by an older Dock, has no exemption yet; asking again is harmless.
    const tablet = deps.scanner.find(p.serial);
    return withNotes(deps, result, tablet ? [await exemptFromBattery(deps, tablet.adbSerial, step), blocked, await allowScreenshots(deps, tablet.adbSerial, step), await setDisplayQuietly(deps, tablet.adbSerial, step)] : []);
  });
}

/**
 * Removes the Guard from a tablet with no prompt, for a device that was removed in the panel while docked. The Guard
 * gives up Device Owner itself when it hears the removal (only then can Android uninstall it), so this waits for that
 * and then runs `adb uninstall`. Returns the sentence the Server keeps as the result.
 */
export function uninstallGuard(deps: ProvisionDeps, p: UninstallGuardParams): Promise<string> {
  const sleep = deps.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)));
  return withProgress(deps, p.serial, async (step) => {
    const tablet = await freshTablet(deps, p.serial, step);
    const serial = tablet.adbSerial;
    step("Waiting for the Guard to give up Device Owner");
    for (let polls = 0; ; polls++) {
      const policy = await deps.adb.shell(serial, "dumpsys device_policy", { timeoutMs: 30_000 });
      if (!parseDeviceOwner(policy.out)?.startsWith(`${GUARD_PACKAGE}/`)) break;
      if (polls * OWNER_POLL_MS >= OWNER_WAIT_MS) throw new SetupFailed("The Guard is still Device Owner, so Android will not let it be removed. It gives that up when it hears the removal, so it has to be online.");
      await sleep(OWNER_POLL_MS);
    }
    const installed = await deps.adb.shell(serial, `pm path ${GUARD_PACKAGE}`);
    if (!installed.out.includes("package:")) return "The Guard was already gone.";
    step("Removing the Guard");
    for (let tries = 1; ; tries++) {
      try {
        await deps.adb.uninstall(serial, GUARD_PACKAGE);
        return "Guard removed.";
      } catch (e) {
        if (!ADMIN_REFUSAL.test(e instanceof Error ? e.message : String(e)) || tries >= UNINSTALL_TRIES) throw e;
        await sleep(OWNER_POLL_MS);
      }
    }
  });
}

/** Both: install, then pair. Returns the Guard's own answer. Throws SetupFailed with the reason otherwise. */
export function setupTablet(deps: ProvisionDeps, p: SetupTabletParams): Promise<string> {
  return withProgress(deps, p.serial, async (step) => {
    const notes = await install(deps, p, step);
    const tablet = deps.scanner.find(p.serial);
    const paired = await pair(deps, p, step, tablet);
    return withNotes(deps, paired, [...notes, tablet ? await setDisplayQuietly(deps, tablet.adbSerial, step) : null]);
  });
}

/**
 * The longest run typed in one `input text` call. Short enough that a slow tablet does not drop keys, long enough that a
 * password is a handful of calls.
 */
const TYPE_CHUNK = 16;

/**
 * Splits a password into the arguments of `adb shell input text`. `input text` turns `%s` into a space, so a space is
 * written that way and a `%` is typed on its own, which also stops a `%` followed by an `s` from becoming a space.
 */
export function typeChunks(password: string): string[] {
  const chunks: string[] = [];
  let run = "";
  const flush = () => { if (run) chunks.push(run); run = ""; };
  for (const ch of password) {
    if (ch === "%") {
      flush();
      chunks.push("%");
    } else {
      run += ch === " " ? "%s" : ch;
      if (run.length >= TYPE_CHUNK) flush();
    }
  }
  flush();
  return chunks;
}

/** Types `text` into whatever field has focus on the tablet, through `input text`. The text is never logged or put in an error. */
function typeInto(deps: ProvisionDeps, serial: string, text: string, what: "email" | "password"): Promise<string> {
  return withProgress(deps, serial, async (step) => {
    const tablet = await freshTablet(deps, serial, step);
    step(`Typing the ${what}`);
    for (const chunk of typeChunks(text)) {
      const r = await deps.adb.shell(tablet.adbSerial, `input text ${q(chunk)}`, { timeoutMs: 30_000 });
      if (r.code !== 0) throw new SetupFailed(`The device would not take the typing: ${firstLine(r.out) || "no answer"}`);
    }
    return what === "email" ? "Email typed." : "Password typed.";
  });
}

/**
 * Types the Quick sign in password into whatever field has focus on the tablet (spec: Provisioning flow, step 6). It goes
 * through `input text`, so it never touches the clipboard. The password is never logged or put in an error.
 */
export const typePassword = (deps: ProvisionDeps, p: TypePasswordParams) => typeInto(deps, p.serial, p.password, "password");

/** Types the Quick sign in email the same way. */
export const typeEmail = (deps: ProvisionDeps, p: TypeEmailParams) => typeInto(deps, p.serial, p.email, "email");

const firstLine = (text: string) => text.split(/\r?\n/).map((l) => l.trim()).find(Boolean) ?? "";
