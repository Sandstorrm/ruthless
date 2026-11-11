import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import WebSocket from "ws";
import { openDb, type Db } from "@/db";
import { disconnectUser, handleUpgrade, isLive } from "./live";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy, setSharedPolicy, setUserPolicy } from "./policies";

let db: Db;
let server: Server;
let url: string;
const open: WebSocket[] = [];

beforeEach(async () => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  server = createServer((_req, res) => res.end());
  server.on("upgrade", (req, socket, head) => handleUpgrade(req, socket, head, db));
  await new Promise<void>((r) => server.listen(0, "127.0.0.1", r));
  url = `ws://127.0.0.1:${(server.address() as AddressInfo).port}/v1/live`;
});
afterEach(async () => {
  for (const ws of open.splice(0)) ws.terminate();
  await new Promise((r) => server.close(r));
});

function device(userId: string) {
  return pairDevice(db, createPairingToken(db, userId).pairingToken)!;
}

/** Connects and resolves once the server has registered the socket (the first ping would take 30 s). */
async function connect(token: string): Promise<WebSocket> {
  const ws = new WebSocket(url, { headers: { Authorization: `Bearer ${token}` } });
  open.push(ws);
  await new Promise<void>((res, rej) => { ws.once("open", () => res()); ws.once("error", rej); });
  return ws;
}

const nextMessage = (ws: WebSocket) => new Promise<unknown>((res) => ws.once("message", (d) => res(JSON.parse(String(d)))));
const quiet = (ws: WebSocket, ms = 150) => new Promise<boolean>((res) => {
  const t = setTimeout(() => res(true), ms);
  ws.once("message", () => { clearTimeout(t); res(false); });
});

describe("live channel", () => {
  it("refuses a connection without a valid device token", async () => {
    const ws = new WebSocket(url, { headers: { Authorization: "Bearer nope" } });
    ws.on("error", () => {}); // The refused handshake is reported here as well.
    open.push(ws);
    const status = await new Promise<number>((res) => ws.once("unexpected-response", (_req, r) => res(r.statusCode ?? 0)));
    expect(status).toBe(401);
  });

  it("tells a User's device when their policy changes, and only theirs", async () => {
    const ada = createUser(db, "Ada").id;
    const bo = createUser(db, "Bo").id;
    const a = device(ada);
    const b = device(bo);
    const wsA = await connect(a.deviceToken);
    const wsB = await connect(b.deviceToken);
    const gotA = nextMessage(wsA);
    setUserPolicy(db, ada, { whitelist: ["x"] });
    expect(await gotA).toMatchObject({ type: "policy_changed", bundleVersion: expect.any(Number) });
    expect(await quiet(wsB)).toBe(true);
  });

  it("tells every device when the shared policy changes", async () => {
    const ada = createUser(db, "Ada").id;
    const bo = createUser(db, "Bo").id;
    const wsA = await connect(device(ada).deviceToken);
    const wsB = await connect(device(bo).deviceToken);
    const both = Promise.all([nextMessage(wsA), nextMessage(wsB)]);
    setSharedPolicy(db, { mode: "blacklist" });
    for (const m of await both) expect(m).toMatchObject({ type: "policy_changed", bundleVersion: expect.any(Number) });
  });

  it("replaces an older connection from the same device and tracks who is live", async () => {
    const d = device(createUser(db, "Ada").id);
    const first = await connect(d.deviceToken);
    const closed = new Promise<number>((res) => first.once("close", (code) => res(code)));
    await connect(d.deviceToken);
    expect(await closed).toBe(1000);
    expect(isLive(d.deviceId)).toBe(true);
  });

  it("disconnects a deleted User", async () => {
    const ada = createUser(db, "Ada").id;
    const ws = await connect(device(ada).deviceToken);
    const closed = new Promise<number>((res) => ws.once("close", (code) => res(code)));
    disconnectUser(ada);
    expect(await closed).toBe(1008);
  });
});
