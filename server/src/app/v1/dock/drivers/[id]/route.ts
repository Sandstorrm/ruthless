import { createReadStream } from "node:fs";
import { Readable } from "node:stream";
import { driverFile } from "@/lib/dock-drivers";
import { notFound } from "@/lib/http";

export const dynamic = "force-dynamic";

/** Public, like the Dock program. A Dock checks what it gets against the list's checksum. */
export async function GET(_req: Request, ctx: { params: Promise<{ id: string }> }) {
  const info = await driverFile((await ctx.params).id);
  if (!info) return notFound();
  return new Response(Readable.toWeb(createReadStream(info.path)) as ReadableStream, {
    headers: { "Content-Type": "text/javascript; charset=utf-8", "Content-Length": String(info.size), "Cache-Control": "no-cache", "X-Content-SHA256": info.sha256 },
  });
}
