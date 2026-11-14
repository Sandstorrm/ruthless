import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { commands, docks, tokens } from "@/db/schema";
import { dispatchDockCommandForTest } from "./dock-test-helpers";
import { DOCK_REMOVAL_GRACE_MS, forgetExpiredDockRemovals, onUninstallDockAck, startDockRemoval } from "./dock-removal";
import { authenticateDock, createDockCode, pairDock } from "./docks";
import { recordDockAck } from "./commands";

let db: Db;
beforeEach(() => { db = openDb(":memory:"); });

const mk = (version = 65) => pairDock(db, createDockCode(db).code, { version, platform: "linux" })!;
const dispatch = () => dispatchDockCommandForTest(db);
const row = (id: string) => db.select().from(docks).where(eq(docks.id, id)).get()!;

describe("startDockRemoval", () => {
  it("marks the Dock and queues the uninstall for 24 hours", () => {
    const { dockId } = mk();
    const now = 5_000_000_000_000;
    const r = startDockRemoval(db, dockId, dispatch(), now);
    expect("command" in r && r.command).toMatchObject({ type: "uninstall_dock", expiresAt: now + DOCK_REMOVAL_GRACE_MS });
    expect(row(dockId).removalRequestedAt).toBe(now);
    expect(startDockRemoval(db, dockId, dispatch(), now + 1)).toEqual({ error: "already_requested" });
  });

  it("refuses a Dock that is unknown, revoked or too old to remove itself", () => {
    expect(startDockRemoval(db, "nope", dispatch())).toEqual({ error: "unknown_dock" });
    const old = mk(64);
    expect(startDockRemoval(db, old.dockId, dispatch())).toEqual({ error: "too_old" });
    expect(row(old.dockId).removalRequestedAt).toBeNull();
    expect(db.select().from(commands).all()).toHaveLength(0);
  });
});

describe("the Dock's answer", () => {
  const ack = (dockId: string, commandId: string, status: "done" | "failed" | "rejected") =>
    recordDockAck(db, dockId, { commandId, status, ackedAt: Date.now() });

  it("done: the Dock is forgotten and its token stops working", () => {
    const d = mk();
    const r = startDockRemoval(db, d.dockId, dispatch()) as { command: { id: string } };
    expect(onUninstallDockAck(db, d.dockId, ack(d.dockId, r.command.id, "done"))).toBe(true);
    expect(row(d.dockId).revokedAt).not.toBeNull();
    expect(authenticateDock(db, new Request("http://x", { headers: { authorization: `Bearer ${d.dockToken}` } }))).toBeNull();
    expect(db.select().from(tokens).where(eq(tokens.dockId, d.dockId)).all().every((t) => t.revokedAt !== null)).toBe(true);
  });

  it("failed or rejected: the removal is cancelled and the Dock stays", () => {
    for (const status of ["failed", "rejected"] as const) {
      const d = mk();
      const r = startDockRemoval(db, d.dockId, dispatch()) as { command: { id: string } };
      expect(onUninstallDockAck(db, d.dockId, ack(d.dockId, r.command.id, status))).toBe(false);
      expect(row(d.dockId)).toMatchObject({ removalRequestedAt: null, revokedAt: null });
    }
  });

  it("ignores other commands' acks", () => {
    const d = mk();
    expect(onUninstallDockAck(db, d.dockId, null)).toBe(false);
  });
});

describe("forgetExpiredDockRemovals", () => {
  it("forgets a Dock that never came back, and only after 24 hours", () => {
    const a = mk(), b = mk();
    const t0 = 5_000_000_000_000;
    startDockRemoval(db, a.dockId, dispatch(), t0);
    expect(forgetExpiredDockRemovals(db, t0 + DOCK_REMOVAL_GRACE_MS - 1)).toEqual([]);
    expect(forgetExpiredDockRemovals(db, t0 + DOCK_REMOVAL_GRACE_MS)).toEqual([a.dockId]);
    expect(row(a.dockId).revokedAt).not.toBeNull();
    expect(row(b.dockId).revokedAt).toBeNull();
  });
});
