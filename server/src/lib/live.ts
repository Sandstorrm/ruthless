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
import { type Command, pendingCommands, queueCommand, recordAck } from "./commands";
import { authenticateDevice } from "./device-auth";
import { notifyPanel } from "./panel-events";
import { LIVE_LABEL, NONCE, signLines } from "./server-key";
import { serverLog } from "./remove-device";
import { liveClientMessageInput } from "./validate";

export type LiveMessage = components["schemas"]["LiveMessage"];

const PING_MS = 30_000;

interface Peer {
  deviceId: string;
  userId: string;
  alive: boolean;
  connectedAt: number;
  /** The nonce of the upgrade request, when the Guard sent one: every frame to it is then signed (schema/IDENTITY.md). */
  nonce?: string;
  /** Why the server ended the connection, when it did (the close code alone cannot say). */
  cause?: "no_pong";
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

export const toHeaders = (h: IncomingHttpHeaders) =>
  new Headers(Object.entries(h).flatMap(([k, v]): [string, string][] => (v === undefined ? [] : [[k, Array.isArray(v) ? v.join(", ") : v]])));

/** Writes a server entry about a device's connection to its log. Never lets a logging problem touch the connection. */
function note(db: Db, deviceId: string, type: string, data: Record<string, unknown>): void {
  try {
    serverLog(db, deviceId, type, data);
  } catch (e) {
    console.warn("Could not log", type, e);
  }
}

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
    const nonce = req.headers["x-ruthless-nonce"];
    const peer: Peer = { ...who, alive: true, connectedAt: Date.now(), ...(typeof nonce === "string" && NONCE.test(nonce) && { nonce }) };
    peers.set(ws, peer);
    note(db, who.deviceId, "live_connected", { replacedPrevious: [...peers.values()].some((p) => p !== peer && p.deviceId === who.deviceId) });
    notifyPanel(); // The device is online now.
    ws.on("pong", () => {
      const p = peers.get(ws);
      if (!p) return;
      p.alive = true;
      db.update(devices).set({ lastSeenAt: Date.now() }).where(eq(devices.id, p.deviceId)).run();
    });
    ws.on("message", (data) => {
      let raw: unknown;
      try {
        raw = JSON.parse(String(data));
      } catch {
        return;
      }
      const m = liveClientMessageInput.safeParse(raw);
      if (m.success) recordAck(db, who.deviceId, m.data.ack);
    });
    ws.on("error", () => ws.terminate());
    ws.on("close", (code, reason) => {
      peers.delete(ws);
      // 1005 and 1006 are "no close frame came": the network went, or the device's process did.
      const text = String(reason);
      const cause = peer.cause ?? (text === "replaced" || text === "removed" ? text : code === 1005 || code === 1006 ? "lost" : "closed");
      note(db, who.deviceId, "live_disconnected", { cause, code, upMs: Date.now() - peer.connectedAt });
      notifyPanel();
    });
    sendPending(db, who.deviceId); // Anything queued while it was away.
  });
}

/** Called once at server start. */
export function installLive(): void {
  const h = hub();
  g.__ruthlessLiveUpgrade = handleUpgrade;
  setInterval(() => {
    for (const [ws, p] of h.peers) {
      if (!p.alive) {
        p.cause = "no_pong";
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

/** How long a queued sync stays worth running. The Guard pulls after every reconnect, so a stale one is only noise. */
const SYNC_EXPIRY_MS = 10 * 60 * 1000;

/** Asks a device to pull its policy now, as a `sync_policy` command. Offline devices are skipped: they pull when they connect. */
export function requestSync(db: Db, deviceId: string): boolean {
  if (!isLive(deviceId)) return false;
  return dispatchCommand(db, deviceId, { type: "sync_policy", expiresAt: Date.now() + SYNC_EXPIRY_MS }) !== null;
}

/** Asks one User's online devices (or everyone's, without `userId`) to pull their policy. */
export function notifyPolicyChanged(db: Db, userId?: string): void {
  const { peers } = hub();
  for (const p of peers.values()) if (!userId || p.userId === userId) requestSync(db, p.deviceId);
}

/** What goes over the socket: plain JSON, or `<signature>\n<json>` when the Guard asked for signed frames. */
export function frame(db: Db, peer: { nonce?: string }, json: string): string {
  return peer.nonce ? `${signLines(db, LIVE_LABEL, [peer.nonce, json])}\n${json}` : json;
}

/** Sends the device's unacknowledged commands, oldest first, if it is online. Sending one again is safe: the Guard answers repeats with its earlier ack. */
export function sendPending(db: Db, deviceId: string): void {
  for (const [ws, p] of hub().peers) {
    if (p.deviceId !== deviceId || ws.readyState !== ws.OPEN) continue;
    for (const command of pendingCommands(db, deviceId)) ws.send(frame(db, p, JSON.stringify({ type: "command", command } satisfies LiveMessage)));
  }
}

/** Queues a command and sends it at once if the device is online. Returns null when the device is unknown or removed. */
export function dispatchCommand(db: Db, deviceId: string, input: { type: string; params?: Record<string, unknown>; expiresAt?: number }): Command | null {
  const command = queueCommand(db, deviceId, input);
  if (command) sendPending(db, deviceId);
  return command;
}

/** Drops a User's live connections, for when the User is deleted. */
export function disconnectUser(userId: string): void {
  for (const [ws, p] of hub().peers) if (p.userId === userId) ws.close(1008, "removed");
}

/** Drops a device's live connection, for when the Guard was removed from it or the device moved to another User (it reconnects at once and pulls its policy). */
export function disconnectDevice(deviceId: string): void {
  for (const [ws, p] of hub().peers) if (p.deviceId === deviceId) ws.close(1000, "removed");
}
