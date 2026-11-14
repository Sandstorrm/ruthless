import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { commands, docks } from "@/db/schema";
import { dispatchDockCommandForTest } from "./dock-test-helpers";
import { createDockCode, pairDock } from "./docks";
import { queueDockUpdates, startDockUpdate } from "./dock-update";

let db: Db;
beforeEach(() => { db = openDb(":memory:"); });

const latest = { version: 66, sha256: "a".repeat(64) };
const mk = (version: number | null) => {
  const { dockId } = pairDock(db, createDockCode(db).code, { version: version ?? 0, platform: "linux" })!;
  if (version === null) db.update(docks).set({ version: null }).where(eq(docks.id, dockId)).run();
  return dockId;
};
const options = (live: string[], now?: number) => ({ latest, isLive: (id: string) => live.includes(id), dispatch: dispatchDockCommandForTest(db), now });

describe("queueDockUpdates", () => {
  it("updates an online Dock that is behind", () => {
    const id = mk(65);
    expect(queueDockUpdates(db, options([id]))).toBe(1);
    const row = db.select().from(commands).where(eq(commands.dockId, id)).get()!;
    expect(row).toMatchObject({ type: "update_dock", status: "pending" });
    expect(JSON.parse(row.params!)).toEqual({ version: 66, sha256: latest.sha256 });
  });

  it("leaves alone a Dock that is current, offline, unknown, or too old to know the command", () => {
    const current = mk(66), offline = mk(65), unknown = mk(null), old = mk(64);
    expect(queueDockUpdates(db, options([current, unknown, old]))).toBe(0);
    expect(db.select().from(commands).all()).toHaveLength(0);
    expect(offline).toBeTruthy();
  });

  it("does not send again while one waits, within the hour, or after three tries", () => {
    const id = mk(65);
    const t0 = Date.now();
    expect(queueDockUpdates(db, options([id], t0))).toBe(1);
    expect(queueDockUpdates(db, options([id], t0 + 60_000))).toBe(0); // still pending
    db.update(commands).set({ status: "failed" }).run();
    expect(queueDockUpdates(db, options([id], t0 + 30 * 60_000))).toBe(0); // within the hour
    expect(queueDockUpdates(db, options([id], t0 + 61 * 60_000))).toBe(1);
    db.update(commands).set({ status: "failed" }).run();
    expect(queueDockUpdates(db, options([id], t0 + 130 * 60_000))).toBe(1);
    db.update(commands).set({ status: "failed" }).run();
    expect(queueDockUpdates(db, options([id], t0 + 200 * 60_000))).toBe(0); // three tries for this version
  });

  it("skips a Dock that is being removed", () => {
    const id = mk(65);
    db.update(docks).set({ removalRequestedAt: Date.now() }).where(eq(docks.id, id)).run();
    expect(queueDockUpdates(db, options([id]))).toBe(0);
  });
});

describe("startDockUpdate (the panel's button)", () => {
  it("sends the command at once, even after the sweep gave up", () => {
    const id = mk(65);
    for (let i = 0; i < 3; i++) expect("command" in startDockUpdate(db, id, options([id]))).toBe(true);
  });

  it("says why it cannot", () => {
    const old = mk(64), current = mk(66), offline = mk(65);
    expect(startDockUpdate(db, "nope", options([]))).toEqual({ error: "unknown_dock" });
    expect(startDockUpdate(db, old, options([old]))).toEqual({ error: "too_old" });
    expect(startDockUpdate(db, current, options([current]))).toEqual({ error: "up_to_date" });
    expect(startDockUpdate(db, offline, options([]))).toEqual({ error: "offline" });
  });
});
