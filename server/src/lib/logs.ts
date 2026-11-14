import { and, desc, eq, inArray, isNull, lt, sql } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, logChains, logEntries, logFlags } from "@/db/schema";
import type { components } from "@/generated/schema";
import { entryHash, GENESIS_HASH, type LogEntry } from "./log-chain";
import { serverLog } from "./remove-device";

type ChainFlag = components["schemas"]["ChainFlag"];
type FlagKind = ChainFlag["kind"];

const DAY_MS = 24 * 60 * 60 * 1000;
/** A `ts` this far below the previous entry's still counts as normal clock noise. */
const CLOCK_TOLERANCE_MS = 2000;
/** Tamper entries and entries named by a flag outlive ordinary ones. */
const KEEP_TAMPER_DAYS = 365;

export function retentionDays(env: Record<string, string | undefined> = process.env): number {
  const n = Number(env.RUTHLESS_LOG_RETENTION_DAYS);
  return Number.isFinite(n) && n >= 1 ? Math.floor(n) : 90;
}

/**
 * Stores uploaded entries (oldest first) and checks the hash chain, as laid out in schema/LOGS.md.
 * Entries that break the chain are stored anyway and flagged. Already-stored entries are ignored, so retries are safe.
 */
export function ingestLogs(db: Db, deviceId: string, entries: LogEntry[], now = Date.now()): { acceptedThroughSeq: number; headHash?: string; flagged: ChainFlag[] } {
  return db.transaction((tx) => {
    const flagged: ChainFlag[] = [];
    const flag = (kind: FlagKind, seq: number) => {
      flagged.push({ kind, seq });
      tx.insert(logFlags).values({ deviceId, kind, seq, createdAt: now }).run();
    };
    let head = tx.select().from(logChains).where(eq(logChains.deviceId, deviceId)).get() ?? null;

    for (const e of entries) {
      if (head && e.seq <= head.seq) {
        const stored = tx.select({ hash: logEntries.hash }).from(logEntries).where(and(eq(logEntries.deviceId, deviceId), eq(logEntries.seq, e.seq))).get();
        // A retry matches what we hold. A different entry under a seq we hold means history was rewritten.
        if (stored && stored.hash !== e.hash) {
          const seen = tx.select({ id: logFlags.id }).from(logFlags).where(and(eq(logFlags.deviceId, deviceId), eq(logFlags.kind, "bad_hash"), eq(logFlags.seq, e.seq))).get();
          if (!seen) flag("bad_hash", e.seq);
        }
        continue;
      }
      const expected = (head?.seq ?? 0) + 1;
      if (e.seq > expected) flag("gap", expected);
      else if (e.prevHash !== (head?.hash ?? GENESIS_HASH)) flag("bad_prev_hash", e.seq);
      if (entryHash(e) !== e.hash) flag("bad_hash", e.seq);
      if (head && e.ts < head.ts - CLOCK_TOLERANCE_MS) flag("clock_moved_back", e.seq);

      tx.insert(logEntries).values({
        deviceId, seq: e.seq, ts: e.ts, bootElapsedMs: e.bootElapsedMs ?? null, type: e.type,
        data: JSON.stringify(e.data), prevHash: e.prevHash, hash: e.hash, receivedAt: now,
      }).run();
      head = { deviceId, seq: e.seq, hash: e.hash, ts: e.ts };
    }
    if (head) {
      tx.insert(logChains).values(head)
        .onConflictDoUpdate({ target: logChains.deviceId, set: { seq: head.seq, hash: head.hash, ts: head.ts } }).run();
    }
    return { acceptedThroughSeq: head?.seq ?? 0, ...(head && { headHash: head.hash }), flagged };
  });
}

/** Deletes expired entries (and the flags that outlived them). Returns how many entries went. */
export function deleteOldLogs(db: Db, now = Date.now(), days = retentionDays()): number {
  const ordinary = now - days * DAY_MS;
  const long = now - Math.max(days, KEEP_TAMPER_DAYS) * DAY_MS;
  const flagged = sql`EXISTS (SELECT 1 FROM ${logFlags} f WHERE f.device_id = ${logEntries.deviceId} AND f.seq = ${logEntries.seq})`;
  const a = db.delete(logEntries).where(and(lt(logEntries.receivedAt, ordinary), sql`${logEntries.type} <> 'tamper'`, sql`NOT ${flagged}`)).run();
  const b = db.delete(logEntries).where(lt(logEntries.receivedAt, long)).run();
  db.delete(logFlags).where(lt(logFlags.createdAt, long)).run();
  return a.changes + b.changes;
}

export interface LogQuery {
  userId?: string;
  deviceId?: string;
  type?: string;
  /** Only entries newer than this ts. */
  since?: number;
  /** Paging: only entries with a ts below this one. */
  before?: number;
  /** Text that must appear in the type or the data (case-insensitive). */
  text?: string;
  limit: number;
}

/** Newest first. Used by the admin API and the Logs screen. */
export function listLogs(db: Db, q: LogQuery) {
  const rows = db
    .select({
      deviceId: logEntries.deviceId, deviceName: devices.name, userId: devices.userId,
      seq: logEntries.seq, ts: logEntries.ts, type: logEntries.type, data: logEntries.data,
    })
    .from(logEntries)
    .innerJoin(devices, eq(devices.id, logEntries.deviceId))
    .where(and(
      q.userId ? eq(devices.userId, q.userId) : undefined,
      q.deviceId ? eq(logEntries.deviceId, q.deviceId) : undefined,
      q.type ? eq(logEntries.type, q.type) : undefined,
      q.since !== undefined ? sql`${logEntries.ts} > ${q.since}` : undefined,
      q.before !== undefined ? lt(logEntries.ts, q.before) : undefined,
      q.text ? sql`(${logEntries.type} || ' ' || ${logEntries.data}) LIKE ${`%${q.text.replace(/[\\%_]/g, "\\$&")}%`} ESCAPE '\\'` : undefined,
    ))
    .orderBy(desc(logEntries.ts), desc(logEntries.seq))
    .limit(q.limit)
    .all();
  return rows.map((r) => ({ ...r, data: JSON.parse(r.data) as Record<string, unknown> }));
}

/** The chain problems still raising the alert: the ones nobody has dismissed. */
export function listFlags(db: Db, q: { userId?: string; deviceId?: string; limit: number }) {
  return db
    .select({ id: logFlags.id, deviceId: logFlags.deviceId, userId: devices.userId, kind: logFlags.kind, seq: logFlags.seq, createdAt: logFlags.createdAt })
    .from(logFlags)
    .innerJoin(devices, eq(devices.id, logFlags.deviceId))
    .where(and(isNull(logFlags.dismissedAt), q.userId ? eq(devices.userId, q.userId) : undefined, q.deviceId ? eq(logFlags.deviceId, q.deviceId) : undefined))
    .orderBy(desc(logFlags.id))
    .limit(q.limit)
    .all();
}

/**
 * Dismisses the open chain problems of a User, a device, or everyone: they stop raising the alert. Nothing is deleted
 * (the flags and the entries they name are kept), and each device the dismissal touched gets an entry of its own, so
 * clearing an alert is itself on the record. Returns how many flags were dismissed.
 */
export function dismissFlags(db: Db, q: { userId?: string; deviceId?: string }, now = Date.now()): number {
  return db.transaction((tx) => {
    const open = listFlags(tx, { ...q, limit: 100_000 });
    if (open.length === 0) return 0;
    tx.update(logFlags).set({ dismissedAt: now }).where(inArray(logFlags.id, open.map((f) => f.id))).run();
    const byDevice = new Map<string, string[]>();
    for (const f of open) byDevice.set(f.deviceId, [...(byDevice.get(f.deviceId) ?? []), f.kind]);
    for (const [deviceId, kinds] of byDevice) serverLog(tx, deviceId, "flags_dismissed", { count: kinds.length, kinds: [...new Set(kinds)] }, now);
    return open.length;
  });
}
