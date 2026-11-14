// The live channel to the Server: commands come in, acks go out. Reconnects by itself.
import WebSocket from "ws";
import type { Command, CommandAck, ServerApi } from "./api";
import { warn } from "./log";

/** The Server pings every 30 seconds; a connection that has been silent for twice that is dead. */
const DEAD_AFTER_MS = 70_000;
const MAX_BACKOFF_MS = 30_000;

export class LiveChannel {
  private ws: WebSocket | null = null;
  private stopped = false;
  private backoff = 1000;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private watchdog: ReturnType<typeof setInterval> | null = null;
  private lastHeard = 0;

  constructor(
    private readonly api: ServerApi,
    private readonly onCommand: (command: Command) => void,
    private readonly onConnected: () => void,
    private readonly onRevoked: () => void,
    /** The Server says a Guard's charger went in or out, or the admin pressed Refresh (`force`): look at the tablets now. */
    private readonly onScan: (force: boolean) => void = () => {},
  ) {}

  start(): void {
    this.stopped = false;
    this.connect();
    this.watchdog = setInterval(() => {
      if (this.ws && Date.now() - this.lastHeard > DEAD_AFTER_MS) this.ws.terminate();
    }, 10_000);
    this.watchdog.unref();
  }

  stop(): void {
    this.stopped = true;
    if (this.timer) clearTimeout(this.timer);
    if (this.watchdog) clearInterval(this.watchdog);
    this.ws?.close();
  }

  get connected(): boolean {
    return this.ws?.readyState === WebSocket.OPEN;
  }

  /** True when the ack went out on the socket. */
  sendAck(ack: CommandAck): boolean {
    if (!this.connected) return false;
    try {
      this.ws!.send(JSON.stringify({ type: "ack", ack }));
      return true;
    } catch {
      return false;
    }
  }

  private connect(): void {
    if (this.stopped) return;
    const ws = new WebSocket(this.api.liveUrl, { headers: { Authorization: this.api.authHeader }, handshakeTimeout: 15_000 });
    this.ws = ws;
    ws.on("open", () => {
      this.backoff = 1000;
      this.lastHeard = Date.now();
      this.onConnected();
    });
    ws.on("ping", () => { this.lastHeard = Date.now(); });
    ws.on("message", (data) => {
      this.lastHeard = Date.now();
      try {
        const m = JSON.parse(String(data)) as { type?: string; command?: Command; force?: unknown };
        if (m.type === "command" && m.command) this.onCommand(m.command);
        else if (m.type === "scan") this.onScan(m.force === true);
      } catch {
        // Not for us.
      }
    });
    ws.on("unexpected-response", (_req, res) => {
      if (res.statusCode === 401) this.onRevoked();
      else warn(`The Server refused the live connection (${res.statusCode}).`);
      res.resume();
    });
    ws.on("error", () => {});
    ws.on("close", () => {
      if (this.ws === ws) this.ws = null;
      if (this.stopped) return;
      this.timer = setTimeout(() => this.connect(), this.backoff);
      this.backoff = Math.min(this.backoff * 2, MAX_BACKOFF_MS);
    });
  }
}
