// The running Dock: keeps the Server told about the tablets, and runs the commands it sends.
import { join } from "node:path";
import { hostname } from "node:os";
import { serverDrivers } from "./drivers";
import { Keeper } from "./keeper";
import { ServerApi, isRevoked, type Command, type CommandAck, type DockStatus, type DockTablet } from "./api";
import type { DockConfig } from "./config";
import { LiveChannel } from "./live";
import { RealAdb } from "./adb/real";
import type { Adb } from "./adb/types";
import { log, stopLogToFile, warn } from "./log";
import { installGuard, pairTablet, rotateToken, setupTablet, tuneGuard, typeEmail, typePassword, uninstallGuard, updateGuard, type ProvisionDeps } from "./provision";
import { BadParams, CommandRunner, readInstallParams, readPairParams, readRotateParams, readSetupParams, readTuneParams, readTypeEmailParams, readTypePasswordParams, readUninstallParams, readUpdateDockParams, readUpdateParams } from "./runner";
import { TabletScanner } from "./tablets";
import { checkUninstall, removeDock, type UninstallOptions } from "./uninstall";
import { runsAsService, updateDock, type UpdateOptions } from "./update";
import { probeUsb, type UsbProbe } from "./usb";
import { VERSION, VERSION_NAME } from "./version";

const SCAN_MS = 3_000;
/** The Server is told even when nothing changed, as a sign of life. */
/** How often to report when nothing changed, until the Server says (it is the heartbeat interval of the Guards). */
const DEFAULT_REPORT_MS = 5 * 60 * 1000;
/** Exit status that means "revoked": the service must not start again. */
export const EXIT_REVOKED = 3;

export interface ServiceOptions {
  config: DockConfig;
  dataDir: string;
  adb?: Adb;
  /** Finds Android devices with USB debugging off; the real one reads the USB tree on Linux. */
  usb?: UsbProbe;
  /** The bundle that is running, which an update replaces. Defaults to the script node was started with. */
  bundle?: string;
  /** Test doubles for the update and the removal: how they download, check and run commands, and whether this is a service. */
  update?: Partial<Pick<UpdateOptions, "fetchFn" | "check" | "service">>;
  uninstall?: Partial<Pick<UninstallOptions, "run" | "scriptExists" | "isRoot" | "service">>;
  /** Called instead of exiting the process, once an update or a removal is done. For tests. */
  exit?: (code: number) => void;
}

/** What the terminal interface shows. Read it again whenever it may have changed. */
export interface DockState {
  name: string;
  serverUrl: string;
  version: number;
  /** The live channel is open. */
  connected: boolean;
  adbReady: boolean;
  adb?: DockStatus["adb"];
  tablets: DockTablet[];
  /** When the Server last accepted a report, and what went wrong if the latest did not. */
  lastReportAt: number | null;
  reportError: string | null;
}

export interface DockHandle {
  state(): DockState;
  /** Stops the live channel and this Dock's adb server. */
  stop(): Promise<void>;
}

/** Starts the Dock's loops and returns at once; the loops keep the process alive. */
export function runDock(opts: ServiceOptions): DockHandle {
  const { config, dataDir } = opts;
  const api = new ServerApi(config.serverUrl, config.dockToken);
  const adb = opts.adb ?? new RealAdb(dataDir);
  const scanner = new TabletScanner(adb, Date.now, () => void report(true), opts.usb ?? probeUsb);
  const keeper = new Keeper({
    adb, source: serverDrivers(config.serverUrl, dataDir),
    setBusy: (serial, text) => scanner.setBusy(serial, text), setNotice: (serial, notice) => scanner.setNotice(serial, notice),
  });
  let adbInfo: DockStatus["adb"];
  let lastSent = "";
  let lastSentAt = 0;
  let reporting = false;
  let reportAgain = false;
  let reportAgainForced = false;
  let reportEveryMs = DEFAULT_REPORT_MS;
  let adbReady = false;
  let lastReportAt: number | null = null;
  let reportError: string | null = null;

  const exit = opts.exit ?? ((code: number) => process.exit(code));
  /** Set once this Dock has said it is removing itself: the Server revokes it at that moment, and that is not news. */
  let removing = false;
  /** Set by `stop`: the loops end, so nothing starts adb again while this Dock is being removed. */
  let stopped = false;
  /** What to do once a command's ack is out (restart, or finish removing). */
  const afterAck = new Map<string, () => Promise<void>>();

  const revoked = () => {
    if (removing) return;
    warn("The Server no longer accepts this Dock. It was revoked in the Admin panel. Stopping.");
    void adb.stop().finally(() => process.exit(EXIT_REVOKED));
  };

  /** Only ever fetch from, and pair with, the Server this Dock was paired with. */
  const ours = (...urls: (string | undefined)[]) => {
    for (const u of urls) if (u !== undefined && u !== config.serverUrl && !u.startsWith(`${config.serverUrl}/`)) throw new BadParams("The command points somewhere other than this Dock's Server.");
    if (!adbReady) throw new Error("adb is not ready on this Dock yet.");
  };
  const deps = { adb, scanner, dataDir, keeper };
  /** Runs a command that can leave things unset, and hands those back beside the result, for the Server's log. */
  const withProblems = async (run: (d: ProvisionDeps) => Promise<string>) => {
    const problems: string[] = [];
    return { detail: await run({ ...deps, problems }), problems };
  };

  const runner = new CommandRunner({
    setup_tablet: async (params) => {
      const p = readSetupParams(params);
      ours(p.apkUrl, p.serverUrl);
      return withProblems((d) => setupTablet(d, p));
    },
    install_guard: async (params) => {
      const p = readInstallParams(params);
      ours(p.apkUrl);
      return withProblems((d) => installGuard(d, p));
    },
    pair_tablet: async (params) => {
      const p = readPairParams(params);
      ours(p.serverUrl);
      return withProblems((d) => pairTablet(d, p));
    },
    // The address in this command is the Server's current one, which may differ from the one this Dock was paired with: that is the point.
    rotate_token: async (params) => {
      const p = readRotateParams(params);
      ours();
      return rotateToken(deps, p);
    },
    tune_guard: async (params) => {
      const p = readTuneParams(params);
      ours();
      return withProblems((d) => tuneGuard(d, p));
    },
    type_password: async (params) => {
      const p = readTypePasswordParams(params);
      ours();
      return typePassword(deps, p);
    },
    type_email: async (params) => {
      const p = readTypeEmailParams(params);
      ours();
      return typeEmail(deps, p);
    },
    update_guard_adb: async (params) => {
      const p = readUpdateParams(params);
      ours(p.apkUrl);
      return withProblems((d) => updateGuard(d, p));
    },
    uninstall_guard: async (params) => {
      const p = readUninstallParams(params);
      ours();
      return uninstallGuard(deps, p);
    },
    update_dock: async (params, command) => {
      const p = readUpdateDockParams(params);
      const service = opts.update?.service ?? runsAsService();
      const detail = await updateDock({ serverUrl: config.serverUrl, bundle: opts.bundle ?? process.argv[1]!, current: VERSION, params: p, service, ...opts.update });
      // Only a Dock that really changed restarts; a repeat that finds it already current just answers.
      if (p.version > VERSION) afterAck.set(command.id, async () => { log("Restarting on the new version."); await stop(); exit(0); });
      return detail;
    },
    uninstall_dock: async (params, command) => {
      void params;
      const o = { dataDir, service: opts.uninstall?.service ?? runsAsService(), ...opts.uninstall };
      await checkUninstall(o); // Throws, for the panel, if it could not remove itself.
      removing = true;
      afterAck.set(command.id, async () => {
        log("Removing this Dock from this computer.");
        await stop();
        stopLogToFile();
        try {
          await removeDock(o);
        } catch (e) {
          // The Server has already forgotten this Dock, so there is nothing to come back to: say what is left to do.
          console.error(`Ruthless Dock: could not finish removing itself: ${e instanceof Error ? e.message : e}`);
          return exit(1);
        }
        exit(3); // 3 is "revoked": the service is not started again.
      });
      return "Removing itself now.";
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
      return sendAck(ack).then(async () => {
        const after = afterAck.get(command.id);
        afterAck.delete(command.id);
        if (after && ack.status === "done") {
          await new Promise((r) => setTimeout(r, 1000)); // The ack goes out on the socket; give it a moment before this process goes.
          await after();
        } else if (ack.status !== "done" && command.type === "uninstall_dock") removing = false;
      });
    });
  };

  const live = new LiveChannel(api, onCommand, () => { log("Connected to the Server."); void report(true); }, revoked, (force) => void rescan(force));

  /** Looks at the tablets and tells the Server if anything changed. The loop does this every few seconds, and the Server asks for it at once when a Guard's charger goes in or out. */
  const scansRunning = new Set<Promise<void>>();
  function rescan(force = false): Promise<void> {
    const p = scanOnce(force);
    scansRunning.add(p);
    void p.finally(() => scansRunning.delete(p));
    return p;
  }

  async function scanOnce(force: boolean): Promise<void> {
    if (stopped) return;
    if (adbReady) {
      try {
        const before = JSON.stringify(scanner.tablets);
        await scanner.scan(force);
        if (JSON.stringify(scanner.tablets) !== before) log(describe(scanner.tablets));
      } catch (e) {
        warn(`Could not list devices: ${e instanceof Error ? e.message : e}`);
      }
    }
    await report(force); // A refresh is answered even when nothing changed, so the panel knows the Dock is alive.
  }

  /** Tells the Server what this Dock sees, when it changed or it has been a while. A report asked for while one is going out is sent when that one is done. */
  async function report(force = false): Promise<void> {
    if (removing) return; // The Server has forgotten this Dock, or is about to.
    if (reporting) {
      reportAgain = true;
      reportAgainForced ||= force;
      return;
    }
    reporting = true;
    try {
      const status: DockStatus = { version: VERSION, platform: process.platform, hostname: hostname(), ...(adbInfo && { adb: adbInfo }), tablets: scanner.tablets };
      const body = JSON.stringify(status);
      const now = Date.now();
      if (!force && body === lastSent && now - lastSentAt < reportEveryMs) return;
      const reply = await api.putStatus(status);
      if (reply.heartbeatIntervalMs) reportEveryMs = reply.heartbeatIntervalMs;
      lastSent = body;
      lastSentAt = now;
      lastReportAt = now;
      reportError = null;
    } catch (e) {
      if (isRevoked(e)) revoked();
      else {
        const message = e instanceof Error ? e.message : String(e);
        // One line when it starts failing, not one every few seconds.
        if (reportError === null) warn(`Could not reach the Server: ${message}`);
        reportError = message;
      }
    } finally {
      reporting = false;
      if (reportAgain) {
        reportAgain = false;
        const again = reportAgainForced;
        reportAgainForced = false;
        void report(again);
      }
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

  /**
   * A device whose maker stops the Guard in the background gets it allowed as soon as it is plugged in (keeper.ts). That
   * takes a while on one screen, so the scans do not wait for it.
   */
  let keeping = false;
  const keepAllowed = () => {
    if (stopped || !adbReady || keeping) return;
    keeping = true;
    const p: Promise<void> = keeper.check(scanner.tablets)
      .catch((e) => warn(`Could not check the devices: ${e instanceof Error ? e.message : e}`))
      .finally(() => { keeping = false; scansRunning.delete(p); });
    scansRunning.add(p); // So `stop` waits for it too.
  };

  const loop = async () => {
    while (!stopped) {
      await rescan();
      keepAllowed();
      await new Promise((r) => setTimeout(r, SCAN_MS));
    }
  };

  const stop = async () => {
    stopped = true;
    live.stop();
    // A scan that is already running would start adb's server again after it was stopped.
    await Promise.allSettled([...scansRunning]);
    await adb.stop();
  };
  const quit = () => void stop().finally(() => process.exit(0));
  process.on("SIGINT", quit);
  process.on("SIGTERM", quit);

  log(`Dock "${config.name}" (version ${VERSION_NAME}) is running. Server: ${config.serverUrl}`);
  live.start();
  void prepareAdb();
  void loop();
  return {
    stop,
    state: () => ({
      name: config.name, serverUrl: config.serverUrl, version: VERSION, connected: live.connected, adbReady, adb: adbInfo, tablets: scanner.tablets, lastReportAt, reportError,
    }),
  };
}

const STATE_TEXT: Record<string, string> = {
  no_debugging: "USB debugging is off",
  adb_blocked: "adb cannot see it, is another adb server running?",
};

/** One line for the terminal. */
export function describe(tablets: { serial: string; state: string; model?: string; notice?: { message: string } }[]): string {
  if (tablets.length === 0) return "No devices attached.";
  // A device adb cannot see may carry the reason itself, which then stands in for the guess.
  const state = (t: (typeof tablets)[number]) => (t.state === "adb_blocked" && t.notice ? t.notice.message : (STATE_TEXT[t.state] ?? t.state));
  return `Devices: ${tablets.map((t) => `${t.model ?? t.serial} (${state(t)})`).join(", ")}`;
}
