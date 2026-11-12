import { getDb } from "@/db";
import { dockBundleInfo, dockScript } from "@/lib/dock-files";
import { json, notFound } from "@/lib/http";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";

export const dynamic = "force-dynamic";

/** Public, like the bundle. The Server URL comes from Settings, not from the request, so a spoofed Host header cannot change where the script downloads from. */
export async function GET() {
  const serverUrl = getSetting(getDb(), SERVER_URL_KEY);
  if (!serverUrl) return json({ error: "server_url_required" }, 409);
  const bundle = await dockBundleInfo();
  if (!bundle) return notFound();
  return new Response(dockScript("install", serverUrl, bundle.sha256), { headers: { "Content-Type": "text/x-shellscript; charset=utf-8", "Cache-Control": "no-store" } });
}
