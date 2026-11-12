// Runs commands from the Server at most once each (spec: Architecture > Command queue). The Server keeps sending a
// command until it has an ack, so a repeat gets the ack it got before; the ledger is on disk so that holds across restarts.
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import type { Command, CommandAck, SetupTabletParams } from "./api";

const KEEP = 200;

export type Handler = (params: Record<string, unknown>) => Promise<string | void>;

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
    const ack = (status: CommandAck["status"], detail?: string): CommandAck => ({ commandId: command.id, status, ackedAt: this.now(), ...(detail && { detail }) });
    if (command.expiresAt !== undefined && this.now() >= command.expiresAt) return ack("expired");
    const handler = this.handlers[command.type];
    if (!handler) return ack("rejected", `This Dock does not run "${command.type}".`);
    try {
      return ack("done", (await handler(command.params ?? {})) || undefined);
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

/** Checks the parameters of `setup_tablet`. */
export function readSetupParams(p: Record<string, unknown>): SetupTabletParams {
  const serial = str(p.serial), serverUrl = str(p.serverUrl), apkUrl = str(p.apkUrl), apkSha256 = str(p.apkSha256), pairingToken = str(p.pairingToken);
  if (!serial || !serverUrl || !apkUrl || !apkSha256 || !pairingToken) throw new BadParams("setup_tablet needs serial, serverUrl, apkUrl, apkSha256 and pairingToken.");
  if (!/^[0-9a-f]{64}$/.test(apkSha256)) throw new BadParams("apkSha256 is not a SHA-256.");
  return { serial, serverUrl, apkUrl, apkSha256, pairingToken, ...(str(p.deviceName) && { deviceName: str(p.deviceName)! }) };
}
