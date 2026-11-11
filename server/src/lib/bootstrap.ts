import { getDb } from "@/db";
import { applyEnvReset, ensureSetupCode } from "./admin-auth";
import { installLive } from "./live";
import { deleteOldLogs } from "./logs";
import { ensureSharedPolicy } from "./policies";

/** Runs once at server start (see instrumentation.ts). */
export function bootstrap(): void {
  const db = getDb();
  ensureSharedPolicy(db);
  applyEnvReset(db);
  ensureSetupCode(db);
  scheduleLogCleanup(db);
  installLive();
  console.log(`[ruthless] Server version ${process.env.RUTHLESS_VERSION ?? "unknown"} ready.`);
}

function scheduleLogCleanup(db: ReturnType<typeof getDb>): void {
  const run = () => {
    try {
      const n = deleteOldLogs(db);
      if (n > 0) console.log(`[ruthless] Log retention removed ${n} entries.`);
    } catch (e) {
      console.error("[ruthless] Log retention failed", e);
    }
  };
  run();
  setInterval(run, 24 * 60 * 60 * 1000).unref();
}
