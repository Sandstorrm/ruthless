import { versionName } from "./version-name";
import { getDb } from "@/db";
import { deleteOldCommands, expireCommands } from "./commands";
import { deleteOldAlerts, sweepOfflineDevices } from "./alerts";
import { applyEnvReset, ensureSetupCode } from "./admin-auth";
import { dispatchDockCommand, installDockLive, isDockLive } from "./dock-live";
import { checkDocking, deleteOldDocking, syncDocked } from "./docking";
import { claimDockedDevices, revokeStaleRotations, rotateTokensDue } from "./token-rotation";
import { scrubSetupTokens } from "./dock-setup";
import { latestGuard } from "./guard-build";
import { queueGuardUpdates } from "./guard-update";
import { dispatchCommand, installLive, isLive } from "./live";
import { forgetExpiredDockRemovals } from "./dock-removal";
import { latestDock, queueDockUpdates } from "./dock-update";
import { forgetExpiredRemovals } from "./remove-device";
import { deleteOldLogs } from "./logs";
import { ensureSharedPolicy } from "./policies";
import { reconcileNewApps } from "./new-apps";
import { ensureServerKey } from "./server-key";

/** Runs once at server start (see instrumentation.ts). */
export function bootstrap(): void {
  const db = getDb();
  ensureSharedPolicy(db);
  decideNewApps(db);
  applyEnvReset(db);
  ensureServerKey(db);
  ensureSetupCode(db);
  scheduleLogCleanup(db);
  scheduleRemovalSweep(db);
  scheduleCommandSweep(db);
  scheduleGuardUpdates(db);
  scheduleDockUpdates(db);
  installLive();
  installDockLive();
  console.log(`[ruthless] Server version ${process.env.RUTHLESS_VERSION ? versionName(Number(process.env.RUTHLESS_VERSION)) : "unknown"} ready.`);
}

/** Apps devices reported before this feature existed (or while the Server was down) get decided now, not at the next report. */
function decideNewApps(db: ReturnType<typeof getDb>): void {
  try {
    const n = reconcileNewApps(db);
    if (n > 0) console.log(`[ruthless] Decided ${n} new app(s).`);
  } catch (e) {
    console.error("[ruthless] New apps check failed", e);
  }
}

function scheduleLogCleanup(db: ReturnType<typeof getDb>): void {
  const run = () => {
    try {
      const n = deleteOldLogs(db);
      if (n > 0) console.log(`[ruthless] Log retention removed ${n} entries.`);
      const c = deleteOldCommands(db);
      if (c > 0) console.log(`[ruthless] Removed ${c} old commands.`);
      const k = deleteOldDocking(db);
      if (k > 0) console.log(`[ruthless] Removed ${k} old docking checks and penalties.`);
      const a = deleteOldAlerts(db);
      if (a > 0) console.log(`[ruthless] Removed ${a} old alerts.`);
    } catch (e) {
      console.error("[ruthless] Log retention failed", e);
    }
  };
  run();
  setInterval(run, 24 * 60 * 60 * 1000).unref();
}

/** Devices asked to remove themselves that never came back are forgotten after 24 hours. Checked every hour. */
function scheduleRemovalSweep(db: ReturnType<typeof getDb>): void {
  const run = () => {
    try {
      const gone = forgetExpiredRemovals(db);
      if (gone.length > 0) console.log(`[ruthless] Forgot ${gone.length} device(s) that did not reconnect to be removed.`);
      const docks = forgetExpiredDockRemovals(db);
      if (docks.length > 0) console.log(`[ruthless] Forgot ${docks.length} Dock(s) that did not reconnect to be removed.`);
    } catch (e) {
      console.error("[ruthless] Removal sweep failed", e);
    }
  };
  run();
  setInterval(run, 60 * 60 * 1000).unref();
}

/** Every minute: queued commands that ran out are marked expired, docked tablets are tracked, docking deadlines checked and nightly token rotations queued. */
function scheduleCommandSweep(db: ReturnType<typeof getDb>): void {
  const run = () => {
    try {
      expireCommands(db);
      scrubSetupTokens(db);
      syncDocked(db);
      checkDocking(db);
      rotateTokensDue(db, (dockId, input) => dispatchDockCommand(db, dockId, input));
      claimDockedDevices(db, (dockId, input) => dispatchDockCommand(db, dockId, input), isLive);
      revokeStaleRotations(db);
      sweepOfflineDevices(db, isLive);
    } catch (e) {
      console.error("[ruthless] Command sweep failed", e);
    }
  };
  run();
  setInterval(run, 60 * 1000).unref();
}

/** Every minute: reads the hosted Guard APK's version and pushes it to out-of-date devices (see guard-update.ts). */
function scheduleGuardUpdates(db: ReturnType<typeof getDb>): void {
  const run = async () => {
    try {
      const latest = await latestGuard();
      if (!latest) return;
      const sent = queueGuardUpdates(db, {
        latest, isLive,
        dispatchDevice: (id, input) => dispatchCommand(db, id, input),
        dispatchDock: (id, input) => dispatchDockCommand(db, id, input),
      });
      if (sent.live + sent.adb > 0) console.log(`[ruthless] Guard v${versionName(latest.version)}: update sent live to ${sent.live} and over ADB to ${sent.adb}.`);
    } catch (e) {
      console.error("[ruthless] Guard update sweep failed", e);
    }
  };
  void run();
  setInterval(() => void run(), 60 * 1000).unref();
}

/** Every minute: online Docks that report an older version than the hosted bundle are told to update (see dock-update.ts). */
function scheduleDockUpdates(db: ReturnType<typeof getDb>): void {
  const run = async () => {
    try {
      const latest = await latestDock();
      if (!latest) return;
      const sent = queueDockUpdates(db, { latest, isLive: isDockLive, dispatch: (id, input) => dispatchDockCommand(db, id, input) });
      if (sent > 0) console.log(`[ruthless] Dock v${versionName(latest.version)}: update sent to ${sent} Dock(s).`);
    } catch (e) {
      console.error("[ruthless] Dock update sweep failed", e);
    }
  };
  void run();
  setInterval(() => void run(), 60 * 1000).unref();
}
