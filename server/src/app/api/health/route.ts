import { sql } from "drizzle-orm";
import { getDb } from "@/db";
import { json } from "@/lib/http";

export const dynamic = "force-dynamic";

export function GET() {
  getDb().run(sql`select 1`);
  return json({ ok: true, version: Number(process.env.RUTHLESS_VERSION) });
}
