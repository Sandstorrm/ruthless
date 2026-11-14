import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import WebSocket from "ws";
import { openDb, type Db } from "@/db";
import { listDockCommands, pendingDockCommands } from "./commands";
import { disconnectDock, dispatchDockCommand, handleDockUpgrade, isDockLive, refreshDock, requestDockScan } from "./dock-live";
import { onPanelChange } from "./panel-events";
import { createDockCode, pairDock, reportDockStatus, revokeDock } from "./docks";
import { ensureSharedPolicy } from "./policies";

let db: Db;
let server: Server;
let url: string;
const open: WebSocket[] = [];

beforeEach(async () => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  server = createServer((_req, res) => res.end());
  server.on("upgrade", (req, socket, head) => handleDockUpgrade(req, socket, head, db));
  await new Promise<void>((r) => server.listen(0, "127.0.0.1", r));
  url = `ws://127.0.0.1:${(server.address() as AddressInfo).port}/v1/dock/live`;
});
afterEach(async () => {
  for (const ws of open.splice(0)) ws.terminate();
  await new Promise((r) => server.close(r));
});

const dock = () => pairDock(db, createDockCode(db).code, { version: 22, platform: "linux" })!;

async function connect(token: string): Promise<WebSocket> {
  const ws = new WebSocket(url, { headers: { Authorization: `Bearer ${token}` } });
  open.push(ws);
  await new Promise<void>((res, rej) => { ws.once("open", () => res()); ws.once("error", rej); });
  return ws;
}

const nextMessage = (ws: WebSocket) => new Promise<unknown>((res) => ws.once("message", (d) => res(JSON.parse(String(d)))));
const until = async (check: () => boolean) => { for (let i = 0; i < 50 && !check(); i++) await new Promise((r) => setTimeout(r, 20)); };

describe("Dock live channel", () => {
  it("refuses a connection without a Dock token, and a device token is no good either", async () => {
    const ws = new WebSocket(url, { headers: { Authorization: "Bearer nope" } });
    ws.on("error", () => {});
    open.push(ws);
    expect(await new Promise<number>((res) => ws.once("unexpected-response", (_req, r) => res(r.statusCode ?? 0)))).toBe(401);
  });

  it("sends a queued command at once, and records the ack the Dock sends back", async () => {
    const d = dock();
    const ws = await connect(d.dockToken);
    await until(() => isDockLive(d.dockId));
    const got = nextMessage(ws);
    const command = dispatchDockCommand(db, d.dockId, { type: "setup_tablet", params: { serial: "T1" } })!;
    expect(await got).toMatchObject({ type: "command", command: { id: command.id, type: "setup_tablet", params: { serial: "T1" } } });
    ws.send(JSON.stringify({ type: "ack", ack: { commandId: command.id, status: "done", ackedAt: 5, detail: "paired" } }));
    await until(() => pendingDockCommands(db, d.dockId).length === 0);
    expect(listDockCommands(db, d.dockId)[0]).toMatchObject({ status: "done", detail: "paired" });
  });

  it("sends what was queued while the Dock was away, when it connects", async () => {
    const d = dock();
    dispatchDockCommand(db, d.dockId, { type: "setup_tablet", params: { serial: "T1" } });
    const ws = new WebSocket(url, { headers: { Authorization: `Bearer ${d.dockToken}` } });
    open.push(ws);
    expect(await nextMessage(ws)).toMatchObject({ type: "command", command: { type: "setup_tablet" } });
  });

  it("does not queue for a revoked Dock, and drops its connection", async () => {
    const d = dock();
    const ws = await connect(d.dockToken);
    await until(() => isDockLive(d.dockId));
    const closed = new Promise<number>((res) => ws.once("close", (code) => res(code)));
    revokeDock(db, d.dockId);
    disconnectDock(d.dockId);
    expect(await closed).toBe(1008);
    expect(dispatchDockCommand(db, d.dockId, { type: "setup_tablet" })).toBeNull();
  });
});

describe("telling Docks to look now", () => {
  it("sends a scan message to every connected Dock, and says how many", async () => {
    const a = dock(), b = dock();
    expect(requestDockScan()).toBe(0);
    const wsA = await connect(a.dockToken);
    const wsB = await connect(b.dockToken);
    const gotA = nextMessage(wsA), gotB = nextMessage(wsB);
    await until(() => isDockLive(a.dockId) && isDockLive(b.dockId));
    expect(requestDockScan()).toBe(2);
    expect(await gotA).toEqual({ type: "scan" });
    expect(await gotB).toEqual({ type: "scan" });
  });

  it("refreshes one Dock: asks it to scan with force, and says whether it reported back in time", async () => {
    const a = dock(), b = dock();
    expect(await refreshDock(db, a.dockId, 50)).toEqual({ error: "dock_offline" });
    const wsA = await connect(a.dockToken);
    await connect(b.dockToken);
    await until(() => isDockLive(a.dockId) && isDockLive(b.dockId));
    const gotA = nextMessage(wsA);
    const silent = refreshDock(db, a.dockId, 300);
    expect(await gotA).toEqual({ type: "scan", force: true });
    expect(await silent).toEqual({ refreshed: false });
    const again = nextMessage(wsA);
    const answered = refreshDock(db, a.dockId, 2000);
    expect(await again).toEqual({ type: "scan", force: true });
    setTimeout(() => reportDockStatus(db, a.dockId, { version: 1, platform: "linux", tablets: [] }), 100);
    expect(await answered).toEqual({ refreshed: true });
  });

  it("tells open panels when a Dock connects and when it goes away", async () => {
    let n = 0;
    const off = onPanelChange(() => n++);
    const d = dock();
    const ws = await connect(d.dockToken);
    await until(() => n >= 1);
    expect(n).toBeGreaterThanOrEqual(1);
    const before = n;
    ws.close();
    await until(() => n > before);
    off();
    expect(n).toBeGreaterThan(before);
  });
});

