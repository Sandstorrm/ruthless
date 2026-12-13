// The body of the two timeout routes: all of a User's devices, or one of them.
import { z } from "zod";
import type { Db } from "@/db";
import { json, parseBody } from "./http";
import { isLive } from "./live";
import { notifyPanel } from "./panel-events";
import { endTimeout, extendTimeout, MAX_TIMEOUT_MINUTES, startTimeout, type TimeoutTarget } from "./timeouts";

const minutes = z.int().min(1).max(MAX_TIMEOUT_MINUTES);
const input = z.discriminatedUnion("action", [
  // No minutes: until it is ended.
  z.strictObject({ action: z.literal("start"), minutes: minutes.optional() }),
  z.strictObject({ action: z.literal("extend"), minutes }),
  z.strictObject({ action: z.literal("end") }),
]);

/**
 * Starts, makes longer or ends a timeout. The answer names the devices it was done to (and which were online) and counts
 * those whose Guard is too old for one.
 */
export async function timeoutRequest(req: Request, db: Db, target: TimeoutTarget) {
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const { data } = body;
  const result = data.action === "start" ? startTimeout(db, target, data.minutes ?? null)
    : data.action === "extend" ? extendTimeout(db, target, data.minutes)
    : endTimeout(db, target);
  if (data.action === "start" && result.done.length === 0) {
    return json({ error: "no_capable_device", message: result.unable.length ? "These devices cannot do a timeout yet. Update the Guard on them." : "There are no devices to lock." }, 409);
  }
  notifyPanel();
  return json({ devices: result.done.map((d) => ({ deviceId: d.id, name: d.name, online: isLive(d.id) })), unable: result.unable.length }, 202);
}
