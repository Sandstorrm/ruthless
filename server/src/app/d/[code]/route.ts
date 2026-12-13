import { getDb } from "@/db";
import { dockDeadLinkScript, dockShortScript } from "@/lib/dock-files";
import { formatDockCode, lookUpDockCode, normalizeDockCode } from "@/lib/docks";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";

export const dynamic = "force-dynamic";

const script = (body: string, status = 200) => new Response(body, { status, headers: { "Content-Type": "text/x-shellscript; charset=utf-8", "Cache-Control": "no-store" } });

/**
 * The one-time Dock setup link, short enough to type on another computer. Public: the code in it is the secret. A
 * browser is sent to the page with the command and a Copy button; curl gets a script, so `curl ... | sh` works.
 */
export async function GET(req: Request, ctx: { params: Promise<{ code: string }> }) {
  const { code } = await ctx.params;
  if (req.headers.get("accept")?.includes("text/html")) {
    const shown = formatDockCode(code) ?? (normalizeDockCode(code) || "none");
    return new Response(null, { status: 303, headers: { Location: `/dock-setup/${shown}`, "Cache-Control": "no-store" } });
  }
  const db = getDb();
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl) return script(dockDeadLinkScript("the Server URL is not set in the panel."), 409);
  const found = lookUpDockCode(db, code);
  if (found.state === "locked") return script(dockDeadLinkScript("too many wrong codes. Wait 10 minutes."), 429);
  if (found.state === "dead") return script(dockDeadLinkScript("this setup link was used or has expired. Make a new one in the panel: Settings > Docks > Add a Dock."), 404);
  return script(dockShortScript(serverUrl, found.code));
}
