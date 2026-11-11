import { getDb } from "@/db";
import { isSetUp } from "@/lib/admin-auth";
import { json } from "@/lib/http";

export const dynamic = "force-dynamic";

export function GET() {
  return json({ setupComplete: isSetUp(getDb()) });
}
