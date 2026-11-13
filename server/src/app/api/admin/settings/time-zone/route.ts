import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { getTimeZone, isValidZone, setTimeZone } from "@/lib/zone-time";

export const dynamic = "force-dynamic";

const input = z.strictObject({ timeZone: z.string().min(1).max(100) });

export function GET(req: Request) {
  return requireAdmin(req) ?? json({ timeZone: getTimeZone(getDb()) });
}

/** Sets the time zone the Server reads times of day in (docking deadlines, the nightly token rotation). An IANA name like Europe/London. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  if (!isValidZone(body.data.timeZone)) return json({ error: "invalid_time_zone" }, 400);
  setTimeZone(getDb(), body.data.timeZone);
  return json({ timeZone: body.data.timeZone });
}
