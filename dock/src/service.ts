// The running Dock: keeps the Server told about the tablets, and runs the commands it sends.
import { join } from "node:path";
import { hostname } from "node:os";
import { ServerApi, isRevoked, type Command, type CommandAck, type DockStatus } from "./api";
import type { DockConfig } from "./config";
import { LiveChannel } from "./live";
import { RealAdb } from "./adb/real";
import type { Adb } from "./adb/types";
import { log, warn } from "./log";
import { installGuard, pairTablet, setupTablet } from "./provision";
import { BadParams, CommandRunner, readInstallParams, readPairParams, readSetupParams } from "./runner";
import { TabletScanner } from "./tablets";
import { VERSION } from "./version";

const SCAN_MS = 3_000;
/** The Server is told even when nothing changed, as a sign of life. */
const REPORT_MS = 30_000;
/** Exit status that means "revoked": the service must not start again. */
export const EXIT_REVOKED = 3;

export interface ServiceOptions {
  config: DockConfig;
  dataDir: string;
  adb?: Adb;
}

export async function runDock(opts: ServiceOptions): Promise<never> {
  const { config, dataDir } = opts;
  const api = new ServerApi(config.serverUrl, config.dockToken);
  const adb = opts.adb ?? new RealAdb(dataDir);
  const scanner = new TabletScanner(adb, Date.now, () => void report(true));
  let adbInfo: DockStatus["adb"];
  let lastSent = "";
  let lastSentAt = 0;
  let reporting = false;
  let adbReady = false;

  const revoked = () => {
    warn("The Server no longer accepts this Dock. It was revoked in the Admin panel. Stopping.");
    void adb.stop().finally(() => process.exit(EXIT_REVOKED));
  };

  /** Only ever fetch from, and pair with, the Server this Dock was paired with. */
  const ours = (...urls: (string | undefined)[]) => {
    for (const u of urls) if (u !== undefined && u !== config.serverUrl && !u.startsWith(`${config.serverUrl}/`)) throw new BadParams("The command points somewhere other than this Dock's Server.");
    if (!adbReady) throw new Error("adb is not ready on this Dock yet.");
  };
  const deps = { adb, scanner, dataDir };

  const runner = new CommandRunner({
    setup_tablet: async (params) => {
      const p = readSetupParams(params);
      ours(p.apkUrl, p.serverUrl);
      return setupTablet(deps, p);
    },
    install_guard: async (params) => {
      const p = readInstallParams(params);
      ours(p.apkUrl);
      return installGuard(deps, p);
    },
    pair_tablet: async (params) => {
      const p = readPairParams(params);
      ours(p.serverUrl);
      return pairTablet(deps, p);
    },
  }, join(dataDir, "acks.json"));

  const sendAck = async (ack: CommandAck) => {
    if (live.sendAck(ack)) return;
    await api.postAcks([ack]).catch((e) => {
      if (isRevoked(e)) revoked();
      // Otherwise the Server sends the command again after the next reconnect and the ledger answers it.
    });
  };

  const onCommand = (command: Command) => {
    log(`Command ${command.type} (${command.id.slice(0, 8)})`);
    void runner.run(command).then((ack) => {
      log(`Command ${command.type}: ${ack.status}${ack.detail ? ` (${ack.detail})` : ""}`);
      void report(true);
      return sendAck(ack);
    });
  };

  const live = new LiveChannel(api, onCommand, () => { log("Connected to the Server."); void report(true); }, revoked);

  /** Tells the Server what this Dock sees, when it changed or it has been a while. */
  async function report(force = false): Promise<void> {
    if (reporting) return;
    reporting = true;
    try {
      const status: DockStatus = { version: VERSION, platform: process.platform, hostname: hostname(), ...(adbInfo && { adb: adbInfo }), tablets: scanner.tablets };
      const body = JSON.stringify(status);
      const now = Date.now();
      if (!force && body === lastSent && now - lastSentAt < REPORT_MS) return;
      await api.putStatus(status);
      lastSent = body;
      lastSentAt = now;
    } catch (e) {
      if (isRevoked(e)) revoked();
      else warn(`Could not reach the Server: ${e instanceof Error ? e.message : e}`);
    } finally {
      reporting = false;
    }
  }

  const prepareAdb = async () => {
    for (;;) {
      try {
        adbInfo = await adb.ensure();
        adbReady = true;
        log(`adb ready: ${adbInfo.version} (${adbInfo.source === "system" ? "the one on this computer" : "downloaded"}).`);
        return;
      } catch (e) {
        warn(`${e instanceof Error ? e.message : e} Trying again in a minute.`);
        await new Promise((r) => setTimeout(r, 60_000));
      }
    }
  };

  const loop = async () => {
    for (;;) {
      if (adbReady) {
        try {
          const before = JSON.stringify(scanner.tablets);
          await scanner.scan();
          if (JSON.stringify(scanner.tablets) !== before) log(describe(scanner.tablets));
        } catch (e) {
          warn(`Could not list tablets: ${e instanceof Error ? e.message : e}`);
        }
      }
      await report();
      await new Promise((r) => setTimeout(r, SCAN_MS));
    }
  };

  const stop = () => {
    live.stop();
    void adb.stop().finally(() => process.exit(0));
  };
  process.on("SIGINT", stop);
  process.on("SIGTERM", stop);

  log(`Dock "${config.name}" (version ${VERSION}) is running. Server: ${config.serverUrl}`);
  live.start();
  void prepareAdb();
  return loop() as Promise<never>;
}

/** One line for the terminal. */
export function describe(tablets: { serial: string; state: string; model?: string }[]): string {
  if (tablets.length === 0) return "No tablets attached.";
  return `Tablets: ${tablets.map((t) => `${t.model ?? t.serial} (${t.state})`).join(", ")}`;
}
