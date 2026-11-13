import { getDb } from "@/db";
import { listDockCommands } from "@/lib/commands";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/** The newest commands for a Dock, with their results. Finished setups no longer hold their pairing token or password. */
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const commands = listDockCommands(getDb(), id).map((c) => {
    // A command still waiting keeps its pairing token or password, which is not for the panel's eyes.
    if (!c.params) return c;
    const { pairingToken: _token, deviceToken: _device, password: _password, ...params } = c.params as Record<string, unknown>;
    return { ...c, params };
  });
  return json({ commands });
}
