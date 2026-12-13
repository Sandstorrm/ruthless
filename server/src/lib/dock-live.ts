// The Dock's live channel (`GET /v1/dock/live`, a WebSocket). Like live.ts, for Docks: the Server sends them commands
// and they answer with acks. The custom server (live-server.js) hands upgrade requests here through globalThis.
import type { IncomingMessage } from "node:http";
import type { Duplex } from "node:stream";
import { eq } from "drizzle-orm";
import { WebSocketServer, type WebSocket } from "ws";
import { getDb, type Db } from "@/db";
import { docks } from "@/db/schema";
import { type Command, pendingDockCommands, queueDockCommand, recordDockAck } from "./commands";
import { authenticateDock } from "./docks";
import { onUninstallDockAck } from "./dock-removal";
import { logDockProblems } from "./dock-problems";
import { onDockAck } from "./dock-setup";
import { startUninstall } from "./dock-uninstall";
import { toHeaders, type LiveMessage } from "./live";
import { notifyPanel } from "./panel-events";
import { liveClientMessageInput } from "./validate";

const PING_MS = 30_000;

interface Peer {
  dockId: string;
  alive: boolean;
}

interface Hub {
  wss: WebSocketServer;
  peers: Map<WebSocket, Peer>;
}

const g = globalThis as unknown as { __ruthlessDockLive?: Hub; __ruthlessDockLiveUpgrade?: typeof handleDockUpgrade };

function hub(): Hub {
  g.__ruthlessDockLive ??= { wss: new WebSocketServer({ noServer: true, maxPayload: 64 * 1024 }), peers: new Map() };
  return g.__ruthlessDockLive;
}

/** Authenticates the Dock token and upgrades the connection. A second connection from a Dock replaces the first. */
export function handleDockUpgrade(req: IncomingMessage, socket: Duplex, head: Buffer, db: Db = getDb()): void {
  const who = authenticateDock(db, new Request("http://localhost/v1/dock/live", { headers: toHeaders(req.headers) }));
  if (!who) {
    socket.end("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Bearer\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
    return;
  }
  const { wss, peers } = hub();
  wss.handleUpgrade(req, socket, head, (ws) => {
    for (const [other, p] of peers) if (p.dockId === who.dockId) other.close(1000, "replaced");
    peers.set(ws, { dockId: who.dockId, alive: true });
    notifyPanel(); // The Dock is online now.
    ws.on("pong", () => {
      const p = peers.get(ws);
      if (!p) return;
      p.alive = true;
      db.update(docks).set({ lastSeenAt: Date.now() }).where(eq(docks.id, p.dockId)).run();
    });
    ws.on("message", (data) => {
      let raw: unknown;
      try {
        raw = JSON.parse(String(data));
      } catch {
        return;
      }
      const m = liveClientMessageInput.safeParse(raw);
      if (m.success) {
        const acked = recordDockAck(db, who.dockId, m.data.ack);
        onDockAck(db, who.dockId, acked, (id) => startUninstall(db, id, (dockId, input) => dispatchDockCommand(db, dockId, input)));
        if (logDockProblems(db, acked, m.data.ack)) notifyPanel();
        if (onUninstallDockAck(db, who.dockId, acked)) notifyPanel(); // It is removing itself: forgotten now.
      }
    });
    ws.on("error", () => ws.terminate());
    ws.on("close", () => { peers.delete(ws); notifyPanel(); });
    sendPendingToDock(db, who.dockId); // Anything queued while it was away.
  });
}

/** Called once at server start. */
export function installDockLive(): void {
  const h = hub();
  g.__ruthlessDockLiveUpgrade = handleDockUpgrade;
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

/** True while the Dock holds a live connection. */
export function isDockLive(dockId: string): boolean {
  for (const p of hub().peers.values()) if (p.dockId === dockId) return true;
  return false;
}

/** Sends the Dock's unacknowledged commands, oldest first, if it is online. Sending one again is safe: the Dock answers repeats with its earlier ack. */
export function sendPendingToDock(db: Db, dockId: string): void {
  for (const [ws, p] of hub().peers) {
    if (p.dockId !== dockId || ws.readyState !== ws.OPEN) continue;
    for (const command of pendingDockCommands(db, dockId)) ws.send(JSON.stringify({ type: "command", command } satisfies LiveMessage));
  }
}

/** Queues a command and sends it at once if the Dock is online. Returns null when the Dock is unknown or revoked. */
export function dispatchDockCommand(db: Db, dockId: string, input: { type: string; params?: Record<string, unknown>; expiresAt?: number }): Command | null {
  const command = queueDockCommand(db, dockId, input);
  if (command) sendPendingToDock(db, dockId);
  return command;
}

/**
 * Tells every online Dock to look at its tablets right now (`{"type":"scan"}`, which a Dock that does not know it ignores).
 * Sent when a Guard says its charger went in or out: the Guard knows first, and the Dock is the one that can say whether
 * the tablet is in a Dock, so this saves it waiting for its next scan. Returns how many Docks were told.
 */
export function requestDockScan(): number {
  let told = 0;
  for (const [ws] of hub().peers) {
    if (ws.readyState !== ws.OPEN) continue;
    ws.send(JSON.stringify({ type: "scan" }));
    told++;
  }
  return told;
}

/**
 * The panel's Refresh button: tells one Dock to read every tablet again (`{"type":"scan","force":true}`) and waits for the
 * report it sends back, up to `timeoutMs`. False when the Dock is not connected, or did not report in time (it may be stuck).
 */
export async function refreshDock(db: Db, dockId: string, timeoutMs = 10_000): Promise<{ error: "dock_offline" } | { refreshed: boolean }> {
  const seenAt = () => db.select({ at: docks.lastSeenAt }).from(docks).where(eq(docks.id, dockId)).get()?.at ?? 0;
  const before = seenAt();
  let sent = false;
  for (const [ws, p] of hub().peers) {
    if (p.dockId !== dockId || ws.readyState !== ws.OPEN) continue;
    ws.send(JSON.stringify({ type: "scan", force: true }));
    sent = true;
  }
  if (!sent) return { error: "dock_offline" };
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (seenAt() > before) return { refreshed: true };
    await new Promise((r) => setTimeout(r, 150));
  }
  return { refreshed: false };
}

/** Drops a Dock's live connection, for when it is revoked. */
export function disconnectDock(dockId: string): void {
  for (const [ws, p] of hub().peers) if (p.dockId === dockId) ws.close(1008, "revoked");
}
