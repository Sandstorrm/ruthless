import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import WebSocket from "ws";
import { openDb, type Db } from "@/db";
import { listCommands, pendingCommands } from "./commands";
import { listLogs } from "./logs";
import { deviceCards } from "./panel";
import { disconnectUser, dispatchCommand, handleUpgrade, isLive } from "./live";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy, setSharedPolicy, setUserPolicy } from "./policies";
import { LIVE_LABEL, serverPublicKey, verifyLines } from "./server-key";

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

const until = async (check: () => boolean) => { for (let i = 0; i < 100 && !check(); i++) await new Promise((r) => setTimeout(r, 20)); };

describe("the connection is written down, and the badge follows it", () => {
  const entries = (id: string) => listLogs(db, { deviceId: id, limit: 20 }).filter((e) => e.type.startsWith("live_")).map((e): Record<string, unknown> => ({ type: e.type, ...e.data }));

  it("logs a connect and a clean close, and says online only while connected", async () => {
    const user = createUser(db, "Ada").id;
    const d = device(user);
    expect(deviceCards(db, user)[0].online).toBe(false);
    const ws = await connect(d.deviceToken);
    await until(() => isLive(d.deviceId));
    expect(deviceCards(db, user)[0].online).toBe(true);
    ws.close(1000, "bye");
    await until(() => !isLive(d.deviceId));
    await until(() => entries(d.deviceId).length >= 2);
    expect(entries(d.deviceId)).toMatchObject([{ type: "live_disconnected", cause: "closed", code: 1000 }, { type: "live_connected", replacedPrevious: false }]);
    // Still "seen" a moment ago, yet not online: the old 11 minute window no longer counts.
    expect(deviceCards(db, user)[0]).toMatchObject({ online: false });
    expect(deviceCards(db, user)[0].lastSeenAt).not.toBeNull();
  });

  it("calls a connection that vanished without a goodbye lost", async () => {
    const d = device(createUser(db, "Bo").id);
    const ws = await connect(d.deviceToken);
    await until(() => isLive(d.deviceId));
    ws.terminate();
    await until(() => entries(d.deviceId).some((e) => e.type === "live_disconnected"));
    expect(entries(d.deviceId)[0]).toMatchObject({ type: "live_disconnected", cause: "lost" });
  });

  it("says when a new connection took over from an older one", async () => {
    const d = device(createUser(db, "Cy").id);
    await connect(d.deviceToken);
    await until(() => isLive(d.deviceId));
    await connect(d.deviceToken);
    await until(() => entries(d.deviceId).some((e) => e.type === "live_disconnected"));
    const all = entries(d.deviceId);
    expect(all.find((e) => e.type === "live_disconnected")).toMatchObject({ cause: "replaced" });
    expect(all.filter((e) => e.type === "live_connected").map((e) => e.replacedPrevious).sort()).toEqual([false, true]);
  });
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
    expect(await gotA).toMatchObject({ type: "command", command: { type: "sync_policy", expiresAt: expect.any(Number) } });
    expect(await quiet(wsB)).toBe(true);
  });

  it("tells every device when the shared policy changes", async () => {
    const ada = createUser(db, "Ada").id;
    const bo = createUser(db, "Bo").id;
    const wsA = await connect(device(ada).deviceToken);
    const wsB = await connect(device(bo).deviceToken);
    const both = Promise.all([nextMessage(wsA), nextMessage(wsB)]);
    setSharedPolicy(db, { mode: "blacklist" });
    for (const m of await both) expect(m).toMatchObject({ type: "command", command: { type: "sync_policy" } });
  });

  it("sends plain JSON to a Guard that did not ask for signed frames", async () => {
    const ada = createUser(db, "Ada").id;
    const ws = await connect(device(ada).deviceToken);
    const raw = new Promise<string>((res) => ws.once("message", (d) => res(String(d))));
    setUserPolicy(db, ada, { whitelist: ["x"] });
    expect(JSON.parse(await raw)).toMatchObject({ type: "command" });
  });

  it("signs every frame, with the connection's nonce, for a Guard that sent one", async () => {
    const ada = createUser(db, "Ada").id;
    const nonce = "AAAAAAAAAAAAAAAAAAAAAA";
    const ws = new WebSocket(url, { headers: { Authorization: `Bearer ${device(ada).deviceToken}`, "X-Ruthless-Nonce": nonce } });
    open.push(ws);
    await new Promise<void>((res, rej) => { ws.once("open", () => res()); ws.once("error", rej); });
    const raw = new Promise<string>((res) => ws.once("message", (d) => res(String(d))));
    setUserPolicy(db, ada, { whitelist: ["x"] });
    const text = await raw;
    const [signature, json] = [text.slice(0, text.indexOf("\n")), text.slice(text.indexOf("\n") + 1)];
    expect(JSON.parse(json)).toMatchObject({ type: "command", command: { type: "sync_policy" } });
    expect(verifyLines(serverPublicKey(db), LIVE_LABEL, [nonce, json], signature)).toBe(true);
    expect(verifyLines(serverPublicKey(db), LIVE_LABEL, ["BBBBBBBBBBBBBBBBBBBBBB", json], signature)).toBe(false);
  });

  it("does not queue a sync for a device that is offline", () => {
    const ada = createUser(db, "Ada").id;
    const d = device(ada);
    setUserPolicy(db, ada, { whitelist: ["x"] });
    expect(listCommands(db, d.deviceId)).toEqual([]);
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

  it("sends a command at once to an online device and records its ack", async () => {
    const d = device(createUser(db, "Ada").id);
    const ws = await connect(d.deviceToken);
    const got = nextMessage(ws);
    const command = dispatchCommand(db, d.deviceId, { type: "sync_policy" })!;
    expect(await got).toEqual({ type: "command", command });
    ws.send(JSON.stringify({ type: "ack", ack: { commandId: command.id, status: "done", ackedAt: 42 } }));
    await vi.waitFor(() => expect(pendingCommands(db, d.deviceId)).toEqual([]));
    expect(listCommands(db, d.deviceId)[0]).toMatchObject({ id: command.id, status: "done", ackedAt: 42 });
  });

  it("sends what was queued while the device was away, in order, when it connects", async () => {
    const d = device(createUser(db, "Ada").id);
    const one = dispatchCommand(db, d.deviceId, { type: "sync_policy" })!;
    const two = dispatchCommand(db, d.deviceId, { type: "find_it" })!;
    const ws = new WebSocket(url, { headers: { Authorization: `Bearer ${d.deviceToken}` } });
    open.push(ws);
    const seen: unknown[] = [];
    ws.on("message", (m) => seen.push(JSON.parse(String(m))));
    await vi.waitFor(() => expect(seen).toHaveLength(2));
    expect(seen).toEqual([{ type: "command", command: one }, { type: "command", command: two }]);
  });

  it("sends an unacknowledged command again on reconnect, and not an acknowledged one", async () => {
    const d = device(createUser(db, "Ada").id);
    const first = await connect(d.deviceToken);
    const kept = dispatchCommand(db, d.deviceId, { type: "sync_policy" })!;
    const acked = dispatchCommand(db, d.deviceId, { type: "find_it" })!;
    first.send(JSON.stringify({ type: "ack", ack: { commandId: acked.id, status: "done", ackedAt: 1 } }));
    await vi.waitFor(() => expect(pendingCommands(db, d.deviceId)).toEqual([kept]));
    first.terminate();
    const again = new WebSocket(url, { headers: { Authorization: `Bearer ${d.deviceToken}` } });
    open.push(again);
    expect(await new Promise((res) => again.once("message", (m) => res(JSON.parse(String(m)))))).toEqual({ type: "command", command: kept });
  });

  it("ignores garbage and acks that do not validate", async () => {
    const d = device(createUser(db, "Ada").id);
    const ws = await connect(d.deviceToken);
    const seen: unknown[] = [];
    ws.on("message", (m) => seen.push(JSON.parse(String(m))));
    const c = dispatchCommand(db, d.deviceId, { type: "sync_policy" })!;
    ws.send("not json");
    ws.send(JSON.stringify({ type: "ack", ack: { commandId: c.id, status: "maybe", ackedAt: 1 } }));
    await new Promise((r) => setTimeout(r, 150));
    expect(seen).toEqual([{ type: "command", command: c }]);
    expect(pendingCommands(db, d.deviceId)).toEqual([c]);
  });
});
