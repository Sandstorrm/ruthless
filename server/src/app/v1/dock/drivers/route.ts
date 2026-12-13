import { driverList } from "@/lib/dock-drivers";
import { json } from "@/lib/http";

export const dynamic = "force-dynamic";

/** Public, like the Dock program the drivers belong to. */
export async function GET() {
  return json({ drivers: await driverList() });
}
