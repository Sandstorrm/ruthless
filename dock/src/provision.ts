// Setting up a tablet (spec: Provisioning > Setup flow, steps 2 to 4): check it, install the Guard, make it Device
// Owner, hand it its pairing token. The Server has already made the token and chosen the User.
import { createHash } from "node:crypto";
import { createWriteStream, existsSync, mkdirSync, renameSync, rmSync } from "node:fs";
import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import type { SetupTabletParams } from "./api";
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
}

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

/**
 * Runs the setup and returns the sentence the Server keeps as the result. Throws SetupFailed with the reason otherwise.
 * It looks at the tablet again first: what the panel showed may be out of date.
 */
export async function setupTablet(deps: ProvisionDeps, p: SetupTabletParams): Promise<string> {
  const { adb, scanner } = deps;
  const step = (text: string) => {
    log(`Setting up ${p.serial}: ${text}`);
    scanner.setBusy(p.serial, text);
  };
  try {
    step("Checking the tablet");
    await scanner.scan(true);
    const tablet = scanner.find(p.serial);
    if (!tablet) throw new SetupFailed("The tablet is not attached to this Dock any more.");
    if (tablet.state === "unauthorized") throw new SetupFailed("The tablet is waiting for you to allow USB debugging on its screen.");
    if (tablet.state !== "device") throw new SetupFailed("The tablet is not answering. Unplug it and plug it in again.");
    if (tablet.deviceOwner) throw new SetupFailed(tablet.deviceOwner.startsWith(`${GUARD_PACKAGE}/`) ? "The Guard is already Device Owner on this tablet." : `Another app is already Device Owner (${tablet.deviceOwner}). A factory reset is needed.`);
    if ((tablet.accounts ?? 0) > 0) throw new SetupFailed(`This tablet has ${tablet.accounts} account${tablet.accounts === 1 ? "" : "s"} signed in. Remove them (or factory reset) first; Android will not allow a Device Owner while there are accounts.`);
    const serial = tablet.adbSerial;

    step("Downloading the Guard");
    const apk = await fetchApk(deps, p.apkUrl, p.apkSha256);

    step("Installing the Guard");
    await adb.install(serial, apk);

    step("Making the Guard Device Owner");
    const owner = await adb.shell(serial, `dpm set-device-owner ${ADMIN_COMPONENT}`);
    if (!/\bSuccess\b/.test(owner.out)) throw new SetupFailed(`Android would not make the Guard Device Owner: ${firstLine(owner.out)}`);

    step("Granting usage access");
    await adb.shell(serial, `appops set ${GUARD_PACKAGE} GET_USAGE_STATS allow`);

    step("Pairing the Guard with the Server");
    const sent = await adb.shell(serial,
      `am broadcast -n ${GUARD_PACKAGE}/.ProvisionReceiver -a ${GUARD_PACKAGE}.PROVISION --es server ${q(p.serverUrl)} --es token ${q(p.pairingToken)}`,
      { timeoutMs: 90_000 });
    const result = /data="([^"]*)"/.exec(sent.out)?.[1] ?? "";
    if (!result.startsWith("OK")) throw new SetupFailed(`The Guard did not pair: ${result || firstLine(sent.out) || "no answer"}`);
    return result;
  } finally {
    scanner.setBusy(p.serial, null);
    await scanner.scan(true).catch(() => {});
  }
}

const firstLine = (text: string) => text.split(/\r?\n/).map((l) => l.trim()).find(Boolean) ?? "";
