// The live channel (`GET /v1/live`, a WebSocket). Tells online Guards to pull the policy the moment it changes.
// The sockets belong to the custom server (live-server.js), which hands upgrade requests to `handleUpgrade`
// through globalThis, because Next's route handlers cannot hold a WebSocket open.
import type { IncomingHttpHeaders, IncomingMessage } from "node:http";
import type { Duplex } from "node:stream";
import { eq } from "drizzle-orm";
import { WebSocketServer, type WebSocket } from "ws";
import { getDb, type Db } from "@/db";
import { devices, users } from "@/db/schema";
import type { components } from "@/generated/schema";
import { authenticateDevice } from "./device-auth";

export type LiveMessage = components["schemas"]["LiveMessage"];

const PING_MS = 30_000;

interface Peer {
  deviceId: string;
  userId: string;
  alive: boolean;
}

interface Hub {
  wss: WebSocketServer;
  peers: Map<WebSocket, Peer>;
}

// Next may load this module more than once, so share one hub (as db/index.ts does).
const g = globalThis as unknown as { __ruthlessLive?: Hub; __ruthlessLiveUpgrade?: typeof handleUpgrade };

function hub(): Hub {
  g.__ruthlessLive ??= { wss: new WebSocketServer({ noServer: true, maxPayload: 64 * 1024 }), peers: new Map() };
  return g.__ruthlessLive;
}

const toHeaders = (h: IncomingHttpHeaders) =>
  new Headers(Object.entries(h).flatMap(([k, v]): [string, string][] => (v === undefined ? [] : [[k, Array.isArray(v) ? v.join(", ") : v]])));

/** Authenticates the device token and upgrades the connection. A second connection from a device replaces the first. */
export function handleUpgrade(req: IncomingMessage, socket: Duplex, head: Buffer, db: Db = getDb()): void {
  const who = authenticateDevice(db, new Request("http://localhost/v1/live", { headers: toHeaders(req.headers) }));
  if (!who) {
    socket.end("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Bearer\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
    return;
  }
  const { wss, peers } = hub();
  wss.handleUpgrade(req, socket, head, (ws) => {
    for (const [other, p] of peers) if (p.deviceId === who.deviceId) other.close(1000, "replaced");
    peers.set(ws, { ...who, alive: true });
    ws.on("pong", () => {
      const p = peers.get(ws);
      if (!p) return;
      p.alive = true;
      db.update(devices).set({ lastSeenAt: Date.now() }).where(eq(devices.id, p.deviceId)).run();
    });
    ws.on("message", () => {}); // Nothing is expected from the Guard yet.
    ws.on("error", () => ws.terminate());
    ws.on("close", () => peers.delete(ws));
  });
}

/** Called once at server start. */
export function installLive(): void {
  const h = hub();
  g.__ruthlessLiveUpgrade = handleUpgrade;
  setInterval(() => {
    for (const [ws, p] of h.peers) {
      if (!p.alive) {
        ws.terminate();
        continue;
      }
      p.alive = false;
      ws.ping();
    }
  }, PING_MS).unref();
}

/** True while the device holds a live connection. */
export function isLive(deviceId: string): boolean {
  for (const p of hub().peers.values()) if (p.deviceId === deviceId) return true;
  return false;
}

/** Tells one User's online devices (or everyone's, without `userId`) that their policy bundle changed. */
export function notifyPolicyChanged(db: Db, userId?: string): void {
  const { peers } = hub();
  if (peers.size === 0) return;
  const rows = userId ? db.select().from(users).where(eq(users.id, userId)).all() : db.select().from(users).all();
  const versions = new Map(rows.map((u) => [u.id, u.bundleVersion]));
  for (const [ws, p] of peers) {
    const bundleVersion = versions.get(p.userId);
    if (bundleVersion === undefined || ws.readyState !== ws.OPEN) continue;
    ws.send(JSON.stringify({ type: "policy_changed", bundleVersion } satisfies LiveMessage));
  }
}

/** Tells one device, if it is online, to pull its policy now. Used to hand it a removal request. */
export function nudgeDevice(db: Db, deviceId: string): boolean {
  let sent = false;
  for (const [ws, p] of hub().peers) {
    if (p.deviceId !== deviceId || ws.readyState !== ws.OPEN) continue;
    const user = db.select().from(users).where(eq(users.id, p.userId)).get();
    if (!user) continue;
    ws.send(JSON.stringify({ type: "policy_changed", bundleVersion: user.bundleVersion } satisfies LiveMessage));
    sent = true;
  }
  return sent;
}

/** Drops a User's live connections, for when the User is deleted. */
export function disconnectUser(userId: string): void {
  for (const [ws, p] of hub().peers) if (p.userId === userId) ws.close(1008, "removed");
}

/** Drops a device's live connection, for when the Guard was removed from it. */
export function disconnectDevice(deviceId: string): void {
  for (const [ws, p] of hub().peers) if (p.deviceId === deviceId) ws.close(1000, "removed");
}
