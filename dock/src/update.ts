// Updating the Dock from the Server (`update_dock`): fetch the bundle the Server hosts, check it, swap it in, restart.
import { execFile } from "node:child_process";
import { createHash } from "node:crypto";
import { copyFileSync, existsSync, renameSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import type { UpdateDockParams } from "./api";

/**
 * True when this process is a systemd service, which is what will start the new version after it exits. The unit `dock install`
 * writes says so (`RUTHLESS_DOCK_SERVICE=1`). For a unit from before that, systemd itself must be the parent (pid 1) and have
 * given it a journal; a `nohup` in a terminal has the shell as parent, and merely living in a systemd session does not count.
 */
export const runsAsService = (env: NodeJS.ProcessEnv = process.env, ppid: number = process.ppid): boolean =>
  env.RUTHLESS_DOCK_SERVICE === "1" || (!!env.INVOCATION_ID && !!env.JOURNAL_STREAM && ppid === 1);

/** Runs a bundle with `version` and returns what it printed. A file that does not start fails here, before it replaces anything. */
export const runVersion = (file: string): Promise<string> =>
  new Promise((resolve, reject) => {
    execFile(process.execPath, [file, "version"], { timeout: 15_000 }, (err, stdout) => (err ? reject(new Error(`The new Dock does not start: ${err.message.split("\n")[0]}`)) : resolve(stdout.trim())));
  });

export interface UpdateOptions {
  /** The Server this Dock was paired with; the bundle always comes from there. */
  serverUrl: string;
  /** The bundle that is running, which is replaced. */
  bundle: string;
  /** The version that is running. */
  current: number;
  params: UpdateDockParams;
  service: boolean;
  fetchFn?: typeof fetch;
  check?: (file: string) => Promise<string>;
}

const MAX_BYTES = 20_000_000;

/**
 * Downloads the new bundle next to the running one, checks its SHA-256 and that it starts and reports the version the Server
 * promised, keeps the old one as `dock.mjs.bak`, and moves the new one into place. Returns what to tell the panel; the caller
 * restarts once the ack is out. Throws, with the old bundle untouched, when anything is wrong.
 */
export async function updateDock(o: UpdateOptions): Promise<string> {
  const { params } = o;
  if (params.version <= o.current) return `Already on version ${o.current}.`;
  if (!o.service) throw new Error("This Dock is running in a terminal, not as a service, so it cannot restart itself. Stop it and run the Dock command from Settings > Docks again, or install it with dock install.");
  const staged = join(dirname(o.bundle), "dock.new.mjs");
  try {
    const res = await (o.fetchFn ?? fetch)(`${o.serverUrl}/v1/dock/dock.mjs`, { signal: AbortSignal.timeout(60_000) });
    if (!res.ok) throw new Error(`The Server answered ${res.status} for the new Dock.`);
    const bytes = Buffer.from(await res.arrayBuffer());
    if (bytes.length === 0 || bytes.length > MAX_BYTES) throw new Error("The new Dock is not a usable size.");
    if (createHash("sha256").update(bytes).digest("hex") !== params.sha256) throw new Error("The download does not match the checksum the Server gave. Nothing was changed.");
    writeFileSync(staged, bytes);
    const reported = await (o.check ?? runVersion)(staged);
    if (reported !== String(params.version)) throw new Error(`The new Dock says it is version ${reported}, not ${params.version}. Nothing was changed.`);
    if (existsSync(o.bundle)) copyFileSync(o.bundle, `${o.bundle}.bak`);
    renameSync(staged, o.bundle);
  } finally {
    rmSync(staged, { force: true });
  }
  return `Updated from version ${o.current} to ${params.version}. Restarting.`;
}
