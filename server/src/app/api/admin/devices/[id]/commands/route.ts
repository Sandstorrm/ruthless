import { getDb } from "@/db";
import { listCommands } from "@/lib/commands";
import { json, notFound, parseBody, requireAdmin } from "@/lib/http";
import { dispatchCommand, isLive } from "@/lib/live";
import { commandInput } from "@/lib/validate";

export const dynamic = "force-dynamic";

/** The newest commands for a device, with their results. */
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  return json({ commands: listCommands(getDb(), id) });
}

/** Queues a command. An online device gets it at once; an offline one gets it when it connects, unless it expires first. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const body = await parseBody(req, commandInput);
  if ("error" in body) return body.error;
  const { expiresInMs, ...rest } = body.data;
  const db = getDb();
  const online = isLive(id);
  const command = dispatchCommand(db, id, { ...rest, expiresAt: expiresInMs ? Date.now() + expiresInMs : undefined });
  if (!command) return notFound();
  return json({ command, online }, 202);
}
