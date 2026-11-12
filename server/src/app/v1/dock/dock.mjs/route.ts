import { createReadStream } from "node:fs";
import { Readable } from "node:stream";
import { dockBundleInfo } from "@/lib/dock-files";
import { notFound } from "@/lib/http";

export const dynamic = "force-dynamic";

const headers = (size: number, sha256: string) => ({
  "Content-Type": "text/javascript; charset=utf-8",
  "Content-Length": String(size),
  "Cache-Control": "no-cache",
  "X-Content-SHA256": sha256,
});

/** Public on purpose: a computer that is not paired yet has no token. The run and install scripts check the checksum. */
export async function GET() {
  const info = await dockBundleInfo();
  if (!info) return notFound();
  return new Response(Readable.toWeb(createReadStream(info.path)) as ReadableStream, { headers: headers(info.size, info.sha256) });
}

export async function HEAD() {
  const info = await dockBundleInfo();
  if (!info) return new Response(null, { status: 404 });
  return new Response(null, { headers: headers(info.size, info.sha256) });
}
