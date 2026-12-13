// What a Dock could not set on a device goes into that device's log (`dock_problem`, schema/LOGS.md), where the panel shows it.
import { and, desc, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, logEntries } from "@/db/schema";
import type { components } from "@/generated/schema";
import { serverLog } from "./remove-device";

type Command = components["schemas"]["Command"];
type CommandAck = components["schemas"]["CommandAck"];

/** The commands that set things on a device which already is one (so there is a log to write to). */
const SETS_UP = ["tune_guard", "setup_tablet", "pair_tablet", "update_guard_adb"];
/** When these fail outright the panel shows it nowhere else: nobody is waiting on them. */
const UNWATCHED = ["tune_guard", "update_guard_adb"];
/** Tuning is retried every half hour while a grant is missing, so the same problem is written once in this long. */
export const SAME_PROBLEM_MS = 24 * 60 * 60 * 1000;

/** Writes the log entry an ack calls for. Call it with the command `recordDockAck` returned. True when it wrote one. */
export function logDockProblems(db: Db, command: Command | null, ack: CommandAck, now = Date.now()): boolean {
  if (!command || !SETS_UP.includes(command.type)) return false;
  const problems = ack.status === "done" ? ack.problems ?? []
    : ack.status === "failed" && UNWATCHED.includes(command.type) ? [ack.detail ?? "The Dock could not set the device up."] : [];
  if (problems.length === 0) return false;
  const serial = (command.params as { serial?: string } | undefined)?.serial;
  if (!serial) return false;
  const device = db.select({ id: devices.id }).from(devices).where(and(eq(devices.serial, serial), isNull(devices.removedAt))).get();
  if (!device) return false;
  const last = db.select({ data: logEntries.data, ts: logEntries.ts }).from(logEntries)
    .where(and(eq(logEntries.deviceId, device.id), eq(logEntries.type, "dock_problem"))).orderBy(desc(logEntries.ts)).limit(1).get();
  if (last && now - last.ts < SAME_PROBLEM_MS && JSON.stringify((JSON.parse(last.data) as { problems?: string[] }).problems) === JSON.stringify(problems)) return false;
  serverLog(db, device.id, "dock_problem", { command: command.type, problems }, now);
  return true;
}
