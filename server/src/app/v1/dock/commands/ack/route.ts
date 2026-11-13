import { getDb } from "@/db";
import { recordDockAck } from "@/lib/commands";
import { dispatchDockCommand } from "@/lib/dock-live";
import { onDockAck } from "@/lib/dock-setup";
import { startUninstall } from "@/lib/dock-uninstall";
import { authenticateDock } from "@/lib/docks";
import { parseBody, unauthorized } from "@/lib/http";
import { commandAcksInput } from "@/lib/validate";

export async function POST(req: Request) {
  const db = getDb();
  const who = authenticateDock(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, commandAcksInput);
  if ("error" in body) return body.error;
  for (const ack of body.data.acks) onDockAck(db, who.dockId, recordDockAck(db, who.dockId, ack), (id) => startUninstall(db, id, (dockId, input) => dispatchDockCommand(db, dockId, input)));
  return new Response(null, { status: 204 });
}
