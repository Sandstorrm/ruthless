import { readFileSync } from "node:fs";
import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import { canonicalJson, entryHash, GENESIS_HASH, type LogEntry } from "./log-chain";
import { countFlagsByUser, listFlagGroups, deleteOldLogs, dismissFlags, ingestLogs, listFlags, listLogs, logCursor, parseLogCursor, retentionDays } from "./logs";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { serverLog } from "./remove-device";

const vectors = JSON.parse(readFileSync(new URL("../../../schema/testvectors/log-chain.json", import.meta.url), "utf8"));

let db: Db;
let deviceId: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  const userId = createUser(db, "Ada").id;
  deviceId = pairDevice(db, createPairingToken(db, userId).pairingToken)!.deviceId;
});

/** Builds a correctly chained run of entries starting at `from`. */
const all5 = (n: number) => chain(n);
function chain(count: number, from = 1, prevHash = GENESIS_HASH, ts = 1_700_000_000_000, type = "heartbeat"): LogEntry[] {
  const out: LogEntry[] = [];
  for (let i = 0; i < count; i++) {
    const e = { seq: from + i, ts: ts + i * 1000, bootElapsedMs: 1000 + i * 1000, type, data: { n: i }, prevHash, hash: "" };
    e.hash = entryHash(e);
    out.push(e);
    prevHash = e.hash;
  }
  return out;
}

describe("shared test vectors (schema/testvectors/log-chain.json)", () => {
  it("canonicalises data the same as the Guard", () => {
    for (const c of vectors.canonical) expect(canonicalJson(c.data), c.name).toBe(c.canonical);
  });
  it("hashes a chain the same as the Guard", () => {
    let prev = vectors.genesis;
    for (const e of vectors.chain) {
      expect(e.prevHash).toBe(prev);
      expect(entryHash(e)).toBe(e.hash);
      prev = e.hash;
    }
  });
});

describe("ingestLogs", () => {
  it("accepts a clean chain", () => {
    const r = ingestLogs(db, deviceId, chain(5));
    expect(r).toEqual({ acceptedThroughSeq: 5, headHash: all5(5).at(-1)!.hash, flagged: [] });
    expect(listLogs(db, { deviceId, limit: 10 })).toHaveLength(5);
  });

  it("tells the head of the chain to an upload with no entries, so a Guard can carry on this Server's chain", () => {
    expect(ingestLogs(db, deviceId, [])).toEqual({ acceptedThroughSeq: 0, flagged: [] });
    const all = chain(4);
    ingestLogs(db, deviceId, all);
    expect(ingestLogs(db, deviceId, [])).toEqual({ acceptedThroughSeq: 4, headHash: all[3].hash, flagged: [] });
    // Carrying on from that head raises nothing.
    expect(ingestLogs(db, deviceId, chain(2, 5, all[3].hash, 1_700_000_100_000)).flagged).toEqual([]);
  });

  it("continues a chain across uploads", () => {
    const all = chain(6);
    ingestLogs(db, deviceId, all.slice(0, 3));
    expect(ingestLogs(db, deviceId, all.slice(3))).toEqual({ acceptedThroughSeq: 6, headHash: all[5].hash, flagged: [] });
  });

  it("ignores a retry", () => {
    const all = chain(4);
    ingestLogs(db, deviceId, all);
    expect(ingestLogs(db, deviceId, all)).toEqual({ acceptedThroughSeq: 4, headHash: all[3].hash, flagged: [] });
    expect(listLogs(db, { deviceId, limit: 10 })).toHaveLength(4);
  });

  it("flags a gap, keeps the entries and moves on", () => {
    const all = chain(6);
    const r = ingestLogs(db, deviceId, [...all.slice(0, 2), ...all.slice(4)]);
    expect(r.acceptedThroughSeq).toBe(6);
    expect(r.flagged.map((f) => f.kind)).toContain("gap");
    expect(r.flagged.find((f) => f.kind === "gap")!.seq).toBe(3);
    expect(listLogs(db, { deviceId, limit: 10 })).toHaveLength(4);
  });

  it("flags a first upload that does not start at seq 1", () => {
    const r = ingestLogs(db, deviceId, chain(2, 5));
    expect(r.flagged.find((f) => f.kind === "gap")!.seq).toBe(1);
  });

  it("flags an edited entry as bad_hash", () => {
    const all = chain(3);
    all[1] = { ...all[1], data: { n: 99 } };
    const r = ingestLogs(db, deviceId, all);
    expect(r.flagged).toEqual([{ kind: "bad_hash", seq: 2 }]);
  });

  it("flags an entry that does not link to the one before", () => {
    const all = chain(3);
    const forged = chain(1, 3, "f".repeat(64), 1_700_000_002_000)[0];
    const r = ingestLogs(db, deviceId, [all[0], all[1], forged]);
    expect(r.flagged).toEqual([{ kind: "bad_prev_hash", seq: 3 }]);
  });

  it("flags a first entry that does not start from the genesis hash", () => {
    const r = ingestLogs(db, deviceId, chain(1, 1, "a".repeat(64)));
    expect(r.flagged).toEqual([{ kind: "bad_prev_hash", seq: 1 }]);
  });

  it("flags rewritten history: the same seq with a different hash", () => {
    ingestLogs(db, deviceId, chain(3));
    const other = chain(3, 1, GENESIS_HASH, 1_700_000_000_000, "boot");
    expect(ingestLogs(db, deviceId, other).flagged).toEqual([
      { kind: "bad_hash", seq: 1 }, { kind: "bad_hash", seq: 2 }, { kind: "bad_hash", seq: 3 },
    ]);
    // The same upload again does not pile up more flags.
    expect(ingestLogs(db, deviceId, other).flagged).toEqual([]);
    expect(listLogs(db, { deviceId, limit: 10 }).every((e) => e.type === "heartbeat")).toBe(true);
  });

  it("flags the clock moving back, but not small wobbles", () => {
    const a = chain(2, 1, GENESIS_HASH, 1_700_000_100_000);
    const wobble = chain(1, 3, a[1].hash, 1_700_000_100_000 - 500 + 1000)[0];
    const back = chain(1, 4, wobble.hash, 1_700_000_000_000)[0];
    const r = ingestLogs(db, deviceId, [...a, wobble, back]);
    expect(r.flagged).toEqual([{ kind: "clock_moved_back", seq: 4 }]);
  });

  it("keeps chains of different devices apart", () => {
    const other = pairDevice(db, createPairingToken(db, createUser(db, "Bo").id).pairingToken)!.deviceId;
    ingestLogs(db, deviceId, chain(3));
    expect(ingestLogs(db, other, chain(2))).toMatchObject({ acceptedThroughSeq: 2, flagged: [] });
  });

  it("records flags for the admin", () => {
    ingestLogs(db, deviceId, chain(2, 4));
    expect(listFlags(db, { deviceId, limit: 10 }).map((f) => f.kind)).toEqual(["gap"]);
  });
});

describe("listLogs", () => {
  it("filters by type and pages by ts, newest first", () => {
    ingestLogs(db, deviceId, chain(3));
    ingestLogs(db, deviceId, chain(2, 4, chain(3)[2].hash, 1_700_000_010_000, "tamper"));
    expect(listLogs(db, { deviceId, type: "tamper", limit: 10 }).map((e) => e.seq)).toEqual([5, 4]);
    const page = listLogs(db, { deviceId, limit: 2 });
    expect(page.map((e) => e.seq)).toEqual([5, 4]);
    expect(listLogs(db, { deviceId, limit: 2, before: page[1].ts }).map((e) => e.seq)).toEqual([3, 2]);
  });

  it("pages by cursor without losing entries that share a ts", () => {
    const other = pairDevice(db, createPairingToken(db, createUser(db, "Bo").id).pairingToken)!;
    ingestLogs(db, deviceId, chain(3));
    ingestLogs(db, other.deviceId, chain(3)); // The same ts and seq as the first device's entries.
    const seen: string[] = [];
    let cursor = undefined as ReturnType<typeof parseLogCursor>;
    for (let i = 0; i < 10; i++) {
      const page = listLogs(db, { cursor, limit: 2 });
      if (page.length === 0) break;
      seen.push(...page.map((e) => `${e.deviceId}/${e.seq}`));
      cursor = parseLogCursor(logCursor(page.at(-1)!));
    }
    expect(seen).toHaveLength(6);
    expect(new Set(seen).size).toBe(6);
    // What a page by ts alone does: it steps over the other device's entry that shares the boundary ts.
    const first = listLogs(db, { limit: 1 })[0];
    expect(listLogs(db, { limit: 10, before: first.ts }).length).toBe(4);
  });

  it("lists the Server's own entries newest first even when they share a millisecond, paging included", () => {
    const now = 1_700_000_000_000;
    for (const type of ["a", "b", "c"]) serverLog(db, deviceId, type, {}, now); // Seqs -1, -2, -3: lower is newer.
    expect(listLogs(db, { deviceId, limit: 10 }).map((e) => e.type)).toEqual(["c", "b", "a"]);
    const first = listLogs(db, { deviceId, limit: 1 });
    const rest = listLogs(db, { deviceId, limit: 10, cursor: parseLogCursor(logCursor(first[0])) });
    expect(rest.map((e) => e.type)).toEqual(["b", "a"]);
  });

  it("reads a cursor back, a negative seq included, and rejects other text", () => {
    const c = { ts: 1_700_000_000_000, seq: -4, deviceId: "d4ec7729-3d5f-4145-85bc-da1d2b398713" };
    expect(parseLogCursor(logCursor(c))).toEqual(c);
    expect(parseLogCursor("nope")).toBeUndefined();
    expect(parseLogCursor(undefined)).toBeUndefined();
  });

  it("searches the type and the data, treating % and _ literally", () => {
    const entry = (seq: number, type: string, data: Record<string, unknown>, prev: string) => {
      const e = { seq, ts: 1_700_000_000_000 + seq, bootElapsedMs: 1, type, data, prevHash: prev, hash: "" };
      e.hash = entryHash(e);
      return e;
    };
    const a = entry(1, "app_installed", { package: "com.Example.game" }, GENESIS_HASH);
    const b = entry(2, "app_removed", { package: "com.other_app" }, a.hash);
    const c = entry(3, "heartbeat", { batteryPercent: 50 }, b.hash);
    ingestLogs(db, deviceId, [a, b, c]);
    expect(listLogs(db, { deviceId, text: "example", limit: 10 }).map((e) => e.seq)).toEqual([1]);
    expect(listLogs(db, { deviceId, text: "removed", limit: 10 }).map((e) => e.seq)).toEqual([2]);
    expect(listLogs(db, { deviceId, text: "other_app", limit: 10 }).map((e) => e.seq)).toEqual([2]);
    expect(listLogs(db, { deviceId, text: "other%app", limit: 10 })).toEqual([]);
    expect(listLogs(db, { deviceId, text: "_", limit: 10 }).map((e) => e.seq)).toEqual([2, 1]);
  });
});

describe("retention", () => {
  const DAY = 24 * 60 * 60 * 1000;
  it("deletes old entries, keeps tamper and flagged ones longer, and never fakes a gap", () => {
    const t0 = 1_800_000_000_000;
    const run = chain(3, 1, GENESIS_HASH, t0);
    const tamper = chain(1, 4, run[2].hash, t0 + 3000, "tamper")[0];
    const forged = { ...chain(1, 5, tamper.hash, t0 + 4000)[0], hash: "b".repeat(64) }; // bad_hash: flagged, stored
    expect(ingestLogs(db, deviceId, [...run, tamper, forged], t0).flagged).toEqual([{ kind: "bad_hash", seq: 5 }]);

    expect(deleteOldLogs(db, t0 + 100 * DAY, 90)).toBe(3);
    expect(listLogs(db, { deviceId, limit: 50 }).map((e) => e.seq).sort()).toEqual([4, 5]);

    // The chain head outlives the deleted entries, so the next upload is not a gap.
    const next = chain(1, 6, forged.hash, t0 + 399 * DAY)[0];
    expect(ingestLogs(db, deviceId, [next], t0 + 399 * DAY).flagged).toEqual([]);
    expect(deleteOldLogs(db, t0 + 400 * DAY, 90)).toBe(2);
    expect(listLogs(db, { deviceId, limit: 50 }).map((e) => e.seq)).toEqual([6]);
  });

  it("reads the retention from the environment", () => {
    expect(retentionDays({})).toBe(90);
    expect(retentionDays({ RUTHLESS_LOG_RETENTION_DAYS: "30" } as never)).toBe(30);
    expect(retentionDays({ RUTHLESS_LOG_RETENTION_DAYS: "junk" } as never)).toBe(90);
  });

  it("deletes a device's logs with the device", () => {
    ingestLogs(db, deviceId, chain(2));
    sqliteOf(db).prepare("DELETE FROM devices WHERE id = ?").run(deviceId);
    expect(listLogs(db, { limit: 10 })).toEqual([]);
  });
});

describe("dismissFlags", () => {
  const gap = () => ingestLogs(db, deviceId, chain(2, 5)); // Starts at 5: entries 1 to 4 are missing.

  it("stops the alert but keeps the flag and the entries, and logs the dismissal", () => {
    gap();
    expect(listFlags(db, { limit: 10 })).toHaveLength(1);
    expect(dismissFlags(db, {})).toBe(1);
    expect(listFlags(db, { limit: 10 })).toHaveLength(0);
    expect(sqliteOf(db).prepare("select count(*) n from log_flags").get()).toEqual({ n: 1 });
    expect(sqliteOf(db).prepare("select count(*) n from log_entries where seq > 0").get()).toEqual({ n: 2 });
    const entry = listLogs(db, { type: "flags_dismissed", limit: 5 })[0];
    expect(entry.data).toEqual({ count: 1, kinds: ["gap"] });
    expect(dismissFlags(db, {})).toBe(0);
  });

  it("groups open problems by device and kind, and counts them per User", () => {
    const other = pairDevice(db, createPairingToken(db, createUser(db, "Bo").id).pairingToken)!;
    gap();
    ingestLogs(db, deviceId, chain(1, 20)); // Another gap.
    ingestLogs(db, other.deviceId, chain(2, 9));
    expect(listFlags(db, { deviceId, limit: 1 })).toHaveLength(1);
    const groups = listFlagGroups(db, { deviceId });
    const seqs = listFlags(db, { deviceId, limit: 10 }).map((f) => f.seq);
    expect(groups.map((g) => [g.kind, g.count, g.firstSeq, g.lastSeq])).toEqual([["gap", 2, Math.min(...seqs), Math.max(...seqs)]]);
    expect(groups[0].deviceName).toBeTruthy();
    expect(listFlagGroups(db, {}).reduce((n, g) => n + g.count, 0)).toBe(3);
    expect(listFlagGroups(db, { userId: other.userId }).map((g) => g.count)).toEqual([1]);
    expect(countFlagsByUser(db).get(other.userId)).toBe(1);
    dismissFlags(db, { userId: other.userId });
    expect(countFlagsByUser(db).has(other.userId)).toBe(false);
  });

  it("dismisses only what was asked for, and a later problem raises the alert again", () => {
    const other = pairDevice(db, createPairingToken(db, createUser(db, "Bo").id).pairingToken)!;
    gap();
    ingestLogs(db, other.deviceId, chain(2, 9));
    expect(dismissFlags(db, { userId: other.userId })).toBe(1);
    expect(listFlags(db, { limit: 10 }).map((f) => f.deviceId)).toEqual([deviceId]);
    expect(dismissFlags(db, { deviceId })).toBe(1);
    ingestLogs(db, deviceId, chain(1, 20)); // Another gap.
    expect(listFlags(db, { limit: 10 })).toHaveLength(1);
  });
});
