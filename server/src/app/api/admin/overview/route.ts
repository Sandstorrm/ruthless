import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { latestGuard } from "@/lib/guard-build";
import { dockCards, userCards } from "@/lib/panel";

export const dynamic = "force-dynamic";

/**
 * What the panel's Home page shows, as JSON for the Admin app: every User with their devices (`UserCard`), every Dock with its
 * tablets (`DockCard`) and the Server's version. The same cards the page builds from the database.
 */
export async function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const db = getDb();
  await latestGuard(); // So each device knows whether its Guard is out of date.
  return json({ users: userCards(db), docks: dockCards(db), serverVersion: Number(process.env.RUTHLESS_VERSION) || null });
}
