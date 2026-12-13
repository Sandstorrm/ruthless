// The Dock's side of the Server's `/v1/dock/*` endpoints.
import type { components } from "./generated/schema";

type S = components["schemas"];
export type DockStatus = S["DockStatus"];
export type DockTablet = S["DockTablet"];
export type DockNotice = S["DockNotice"];
export type DockDriver = S["DockDriver"];
export type Command = S["Command"];
export type CommandAck = S["CommandAck"];
export type SetupTabletParams = S["SetupTabletParams"];
export type InstallGuardParams = S["InstallGuardParams"];
export type PairTabletParams = S["PairTabletParams"];
export type UninstallGuardParams = S["UninstallGuardParams"];
export type TuneGuardParams = S["TuneGuardParams"];
export type RotateTokenParams = S["RotateTokenParams"];
export type UpdateGuardAdbParams = S["UpdateGuardAdbParams"];
export type UpdateDockParams = S["UpdateDockParams"];
export type TypePasswordParams = S["TypePasswordParams"];
export type TypeEmailParams = S["TypeEmailParams"];

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

/** The Server no longer accepts this Dock's token: it was revoked. */
export const isRevoked = (e: unknown) => e instanceof ApiError && e.status === 401;

async function request(url: string, init: RequestInit & { token?: string }): Promise<Response> {
  const { token, ...rest } = init;
  const res = await fetch(url, {
    ...rest,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...rest.headers },
    signal: AbortSignal.timeout(15_000),
  });
  if (!res.ok) throw new ApiError(res.status, `${res.status} ${await res.text().then((t) => t.slice(0, 200)).catch(() => "")}`.trim());
  return res;
}

/** Trades the one-time code for this Dock's token. */
export async function pairWithServer(serverUrl: string, code: string, info: { name: string; version: number; platform: string }): Promise<S["DockPairResponse"]> {
  const res = await request(`${serverUrl}/v1/dock/pair`, { method: "POST", body: JSON.stringify({ code, ...info } satisfies S["DockPairRequest"]) });
  return (await res.json()) as S["DockPairResponse"];
}

export class ServerApi {
  constructor(readonly serverUrl: string, private readonly token: string) {}

  async putStatus(status: DockStatus): Promise<S["DockStatusReply"]> {
    const res = await request(`${this.serverUrl}/v1/dock/status`, { method: "PUT", body: JSON.stringify(status), token: this.token });
    return (await res.json()) as S["DockStatusReply"];
  }

  async postAcks(acks: CommandAck[]): Promise<void> {
    await request(`${this.serverUrl}/v1/dock/commands/ack`, { method: "POST", body: JSON.stringify({ acks } satisfies S["CommandAcks"]), token: this.token });
  }

  /** The WebSocket address for the live channel. */
  get liveUrl(): string {
    return `${this.serverUrl.replace(/^http/, "ws")}/v1/dock/live`;
  }

  get authHeader(): string {
    return `Bearer ${this.token}`;
  }
}
