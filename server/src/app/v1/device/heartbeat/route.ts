import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { requestDockScan } from "@/lib/dock-live";
import { noteGuardSetup } from "@/lib/dock-tune";
import { recordHeartbeat } from "@/lib/heartbeat";
import { parseBody, unauthorized } from "@/lib/http";
import { notifyPanel } from "@/lib/panel-events";
import { heartbeatInput } from "@/lib/validate";
import { signed } from "@/lib/signed";
import { dismissTimeout } from "@/lib/timeouts";

async function post(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, heartbeatInput);
  if ("error" in body) return body.error;
  const { changed, chargingChanged } = recordHeartbeat(db, who.deviceId, body.data);
  const linked = noteGuardSetup(db, who.deviceId, body.data);
  const dismissed = body.data.timeoutDismissed !== undefined && dismissTimeout(db, who.deviceId, body.data.timeoutDismissed);
  // The Guard sends one the moment its charger goes in or out. The Docks look at their tablets at once to say whether this
  // is a Dock, and open panels read their data again, so docking shows without waiting for a scan or a timer.
  if (chargingChanged || linked) requestDockScan();
  if (changed || linked || dismissed) notifyPanel();
  return new Response(null, { status: 204 });
}

export const POST = signed(post);
