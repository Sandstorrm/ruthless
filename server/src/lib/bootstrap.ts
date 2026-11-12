import { getDb } from "@/db";
import { deleteOldCommands, expireCommands } from "./commands";
import { applyEnvReset, ensureSetupCode } from "./admin-auth";
import { installDockLive } from "./dock-live";
import { scrubSetupTokens } from "./dock-setup";
import { installLive } from "./live";
import { forgetExpiredRemovals } from "./remove-device";
import { deleteOldLogs } from "./logs";
import { ensureSharedPolicy } from "./policies";

/** Runs once at server start (see instrumentation.ts). */
export function bootstrap(): void {
  const db = getDb();
  ensureSharedPolicy(db);
  applyEnvReset(db);
  ensureSetupCode(db);
  scheduleLogCleanup(db);
  scheduleRemovalSweep(db);
  scheduleCommandSweep(db);
  installLive();
  installDockLive();
  console.log(`[ruthless] Server version ${process.env.RUTHLESS_VERSION ?? "unknown"} ready.`);
}

function scheduleLogCleanup(db: ReturnType<typeof getDb>): void {
  const run = () => {
    try {
      const n = deleteOldLogs(db);
      if (n > 0) console.log(`[ruthless] Log retention removed ${n} entries.`);
      const c = deleteOldCommands(db);
      if (c > 0) console.log(`[ruthless] Removed ${c} old commands.`);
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
    } catch (e) {
      console.error("[ruthless] Removal sweep failed", e);
    }
  };
  run();
  setInterval(run, 60 * 60 * 1000).unref();
}

/** Queued commands whose time ran out are marked expired. Checked every minute. */
function scheduleCommandSweep(db: ReturnType<typeof getDb>): void {
  const run = () => {
    try {
      expireCommands(db);
      scrubSetupTokens(db);
    } catch (e) {
      console.error("[ruthless] Command sweep failed", e);
    }
  };
  run();
  setInterval(run, 60 * 1000).unref();
}
