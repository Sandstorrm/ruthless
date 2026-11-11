import { getDb } from "@/db";
import { applyEnvReset, ensureSetupCode } from "./admin-auth";
import { ensureSharedPolicy } from "./policies";

/** Runs once at server start (see instrumentation.ts). */
export function bootstrap(): void {
  const db = getDb();
  ensureSharedPolicy(db);
  applyEnvReset(db);
  ensureSetupCode(db);
  console.log(`[ruthless] Server version ${process.env.RUTHLESS_VERSION ?? "unknown"} ready.`);
}
