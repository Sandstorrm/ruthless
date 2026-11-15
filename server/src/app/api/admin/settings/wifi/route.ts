import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { clearWifi, saveWifi, WIFI_SECURITIES, wifiState } from "@/lib/setup-wifi";

export const dynamic = "force-dynamic";

const input = z.strictObject({
  ssid: z.string().trim().min(1).max(64).optional(),
  password: z.string().min(1).max(64).optional(),
  security: z.enum(WIFI_SECURITIES).optional(),
  hidden: z.boolean().optional(),
}).refine((v) => Object.values(v).some((x) => x !== undefined), { message: "something to save is required" });

/** The network the setup wizard code joins: its name, security and whether a password is saved. The password itself is never returned. */
export function GET(req: Request) {
  return requireAdmin(req) ?? json(wifiState(getDb()));
}

/** Saves the network. What is left out stays as it was. The result has to be a network Android would join. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const saved = saveWifi(getDb(), body.data);
  return "error" in saved ? json(saved, 400) : json(saved);
}

/** Forgets the network, so the setup code leaves Wi-Fi to be joined by hand. */
export function DELETE(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const db = getDb();
  clearWifi(db);
  return json(wifiState(db));
}
