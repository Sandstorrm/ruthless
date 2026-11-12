import { and, eq, isNull } from "drizzle-orm";
import { z } from "zod";
import { getDb } from "@/db";
import { devices, users } from "@/db/schema";
import { json, notFound, parseBody, requireAdmin } from "@/lib/http";
import { dispatchCommand, isLive } from "@/lib/live";
import { GRANT_COMMAND_TTL_MS } from "@/lib/timers";

export const dynamic = "force-dynamic";

const COMMAND = { start: "grant_app", extend: "extend_grant", revoke: "revoke_grant" } as const;

const input = z.discriminatedUnion("action", [
  z.strictObject({ action: z.enum(["start", "extend"]), app: z.string().min(1).max(255), minutes: z.int().min(1).max(24 * 60) }),
  z.strictObject({ action: z.literal("revoke"), app: z.string().min(1).max(255) }),
]);

/**
 * Starts, extends or revokes a timed grant on all of the User's devices that can run grants (a limit is the User's, so a
 * grant is too). Each device gets a command; the answer says which were online. The commands are in `/devices/:id/commands`.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  if (!db.select().from(users).where(eq(users.id, id)).get()) return notFound();
  const capable = db.select().from(devices).where(and(eq(devices.userId, id), isNull(devices.removedAt))).all()
    .filter((d) => (JSON.parse(d.features) as string[]).includes("timed_grants"));
  if (capable.length === 0) return json({ error: "no_capable_device", message: "None of this User's devices report timed grants." }, 409);
  const { action, app } = body.data;
  const params = body.data.action === "revoke" ? { app } : { app, minutes: body.data.minutes };
  const sent = capable.flatMap((d) => {
    const online = isLive(d.id);
    const command = dispatchCommand(db, d.id, { type: COMMAND[action], params, expiresAt: Date.now() + GRANT_COMMAND_TTL_MS });
    return command ? [{ deviceId: d.id, commandId: command.id, online }] : [];
  });
  return json({ sent }, 202);
}
