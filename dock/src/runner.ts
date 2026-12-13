// Runs commands from the Server at most once each (spec: Architecture > Command queue). The Server keeps sending a
// command until it has an ack, so a repeat gets the ack it got before; the ledger is on disk so that holds across restarts.
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import type { Command, CommandAck, InstallGuardParams, PairTabletParams, RotateTokenParams, SetupTabletParams, TypeEmailParams, TypePasswordParams, TuneGuardParams, UninstallGuardParams, UpdateDockParams, UpdateGuardAdbParams } from "./api";

const KEEP = 200;

/** A handler gets the command's params, and the command itself for the few that act after their ack. */
export type Handler = (params: Record<string, unknown>, command: Command) => Promise<string | Report | void>;

/** A result with what could not be set along the way. */
export interface Report { detail: string; problems: string[] }

/** The most the Server takes in an ack; a longer one would be refused and the command would never finish. */
const DETAIL_MAX = 500;
const PROBLEMS_MAX = 10;
const PROBLEM_MAX = 300;

/** A handler throws this for parameters it cannot use; the ack says `rejected`. */
export class BadParams extends Error {}

export class CommandRunner {
  private ledger: CommandAck[];
  private running = new Map<string, Promise<CommandAck>>();

  constructor(private readonly handlers: Record<string, Handler>, private readonly ledgerFile: string, private readonly now: () => number = Date.now) {
    this.ledger = readLedger(ledgerFile);
  }

  /** The ack for a command, running it first if this is the first time. */
  run(command: Command): Promise<CommandAck> {
    const done = this.ledger.find((a) => a.commandId === command.id);
    if (done) return Promise.resolve(done);
    const going = this.running.get(command.id);
    if (going) return going;
    const p = this.execute(command).then((ack) => {
      this.running.delete(command.id);
      this.ledger.push(ack);
      this.ledger = this.ledger.slice(-KEEP);
      writeLedger(this.ledgerFile, this.ledger);
      return ack;
    });
    this.running.set(command.id, p);
    return p;
  }

  private async execute(command: Command): Promise<CommandAck> {
    const ack = (status: CommandAck["status"], detail?: string, problems: string[] = []): CommandAck => ({
      commandId: command.id, status, ackedAt: this.now(),
      ...(detail && { detail: detail.slice(0, DETAIL_MAX) }),
      ...(problems.length > 0 && { problems: problems.slice(0, PROBLEMS_MAX).map((p) => p.slice(0, PROBLEM_MAX)) }),
    });
    if (command.expiresAt !== undefined && this.now() >= command.expiresAt) return ack("expired");
    const handler = this.handlers[command.type];
    if (!handler) return ack("rejected", `This Dock does not run "${command.type}".`);
    try {
      const result = await handler(command.params ?? {}, command);
      return typeof result === "object" ? ack("done", result.detail, result.problems) : ack("done", result || undefined);
    } catch (e) {
      if (e instanceof BadParams) return ack("rejected", e.message);
      return ack("failed", e instanceof Error ? e.message : String(e));
    }
  }
}

function readLedger(file: string): CommandAck[] {
  try {
    const raw = JSON.parse(readFileSync(file, "utf8")) as unknown;
    return Array.isArray(raw) ? (raw as CommandAck[]).filter((a) => typeof a?.commandId === "string") : [];
  } catch {
    return [];
  }
}

function writeLedger(file: string, ledger: CommandAck[]): void {
  mkdirSync(dirname(file), { recursive: true });
  const tmp = `${file}.tmp`;
  writeFileSync(tmp, JSON.stringify(ledger));
  renameSync(tmp, file);
}

const str = (v: unknown) => (typeof v === "string" && v.length > 0 ? v : null);

const SHA256 = /^[0-9a-f]{64}$/;

/** Checks the parameters of `install_guard`. */
export function readInstallParams(p: Record<string, unknown>): InstallGuardParams {
  const serial = str(p.serial), apkUrl = str(p.apkUrl), apkSha256 = str(p.apkSha256);
  if (!serial || !apkUrl || !apkSha256) throw new BadParams("install_guard needs serial, apkUrl and apkSha256.");
  if (!SHA256.test(apkSha256)) throw new BadParams("apkSha256 is not a SHA-256.");
  return { serial, apkUrl, apkSha256 };
}

/** The Server's other addresses and its public key, when the command has them (a Server from before the identity check sends neither). */
function readIdentity(p: Record<string, unknown>): { serverUrls?: string[]; serverKey?: string } {
  const urls = Array.isArray(p.serverUrls) ? p.serverUrls.filter((u): u is string => typeof u === "string" && /^https?:\/\/\S+$/.test(u)) : [];
  const key = str(p.serverKey);
  if (key && !/^[A-Za-z0-9+/]+=*$/.test(key)) throw new BadParams("serverKey is not a public key.");
  return { ...(urls.length > 0 && { serverUrls: urls }), ...(key && { serverKey: key }) };
}

/** Checks the parameters of `pair_tablet`. */
export function readPairParams(p: Record<string, unknown>): PairTabletParams {
  const serial = str(p.serial), serverUrl = str(p.serverUrl), pairingToken = str(p.pairingToken);
  if (!serial || !serverUrl || !pairingToken) throw new BadParams("pair_tablet needs serial, serverUrl and pairingToken.");
  return { serial, serverUrl, ...readIdentity(p), pairingToken, force: p.force === true };
}

/** Checks the parameters of `rotate_token`. */
export function readRotateParams(p: Record<string, unknown>): RotateTokenParams {
  const serial = str(p.serial), serverUrl = str(p.serverUrl), deviceToken = str(p.deviceToken);
  if (!serial || !serverUrl || !deviceToken) throw new BadParams("rotate_token needs serial, serverUrl and deviceToken.");
  return { serial, serverUrl, ...readIdentity(p), deviceToken };
}

/** Checks the parameters of `uninstall_guard`. */
export function readUninstallParams(p: Record<string, unknown>): UninstallGuardParams {
  const serial = str(p.serial);
  if (!serial) throw new BadParams("uninstall_guard needs serial.");
  return { serial };
}

/** Checks the parameters of `tune_guard`. */
export function readTuneParams(p: Record<string, unknown>): TuneGuardParams {
  const serial = str(p.serial);
  if (!serial) throw new BadParams("tune_guard needs serial.");
  return { serial };
}

/** Checks the parameters of `update_dock`. */
export function readUpdateDockParams(p: Record<string, unknown>): UpdateDockParams {
  const sha256 = str(p.sha256);
  if (typeof p.version !== "number" || !Number.isInteger(p.version) || p.version < 1 || !sha256) throw new BadParams("update_dock needs version and sha256.");
  if (!SHA256.test(sha256)) throw new BadParams("sha256 is not a SHA-256.");
  return { version: p.version, sha256 };
}

/** Checks the parameters of `update_guard_adb`. */
export function readUpdateParams(p: Record<string, unknown>): UpdateGuardAdbParams {
  const serial = str(p.serial), apkUrl = str(p.apkUrl), apkSha256 = str(p.apkSha256);
  if (!serial || !apkUrl || !apkSha256 || typeof p.version !== "number" || !Number.isInteger(p.version) || p.version < 1) throw new BadParams("update_guard_adb needs serial, version, apkUrl and apkSha256.");
  if (!SHA256.test(apkSha256)) throw new BadParams("apkSha256 is not a SHA-256.");
  return { serial, version: p.version, apkUrl, apkSha256 };
}

/** Checks the parameters of `setup_tablet`. */
export function readSetupParams(p: Record<string, unknown>): SetupTabletParams {
  const pair = readPairParams(p);
  const install = readInstallParams(p);
  return { ...install, serverUrl: pair.serverUrl, ...(pair.serverUrls && { serverUrls: pair.serverUrls }), ...(pair.serverKey && { serverKey: pair.serverKey }), pairingToken: pair.pairingToken, ...(str(p.deviceName) && { deviceName: str(p.deviceName)! }) };
}

/** What `adb shell input text` can type: printable ASCII. */
const TYPEABLE = /^[\x20-\x7e]+$/;

/** Checks the parameters of `type_email`: printable ASCII with no spaces. */
export function readTypeEmailParams(p: Record<string, unknown>): TypeEmailParams {
  const serial = str(p.serial), email = str(p.email);
  if (!serial || !email) throw new BadParams("type_email needs serial and email.");
  if (!/^[\x21-\x7e]+$/.test(email)) throw new BadParams("The email has a character that cannot be typed over ADB (only printable ASCII without spaces can be).");
  return { serial, email };
}

/** Checks the parameters of `type_password`. The password is never put in the message. */
export function readTypePasswordParams(p: Record<string, unknown>): TypePasswordParams {
  const serial = str(p.serial), password = str(p.password);
  if (!serial || !password) throw new BadParams("type_password needs serial and password.");
  if (!TYPEABLE.test(password)) throw new BadParams("The password has a character that cannot be typed over ADB (only printable ASCII can be).");
  return { serial, password };
}
