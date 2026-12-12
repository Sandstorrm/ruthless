import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { json, unauthorized } from "@/lib/http";
import { holdScreenshot, MAX_SCREENSHOT_BYTES } from "@/lib/live-tools";
import { signed } from "@/lib/signed";

export const dynamic = "force-dynamic";

/** The Guard's answer to a `screenshot` command: the JPEG, with the command's id in `?commandId=`. Kept in memory for the panel, not stored. */
async function post(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const commandId = new URL(req.url).searchParams.get("commandId");
  if (!commandId) return json({ error: "commandId is required" }, 400);
  if (Number(req.headers.get("content-length") ?? 0) > MAX_SCREENSHOT_BYTES) return json({ error: "too large" }, 413);
  const bytes = Buffer.from(await req.arrayBuffer());
  if (bytes.length === 0 || bytes.length > MAX_SCREENSHOT_BYTES) return json({ error: "empty or too large" }, bytes.length ? 413 : 400);
  if (bytes[0] !== 0xff || bytes[1] !== 0xd8) return json({ error: "not a JPEG" }, 400);
  if (!holdScreenshot(db, who.deviceId, commandId, bytes)) return json({ error: "no such screenshot command" }, 404);
  return json({ ok: true });
}

export const POST = signed(post);
