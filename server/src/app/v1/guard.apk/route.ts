import { createReadStream } from "node:fs";
import { stat } from "node:fs/promises";
import { join } from "node:path";
import { Readable } from "node:stream";
import { notFound } from "@/lib/http";

export const dynamic = "force-dynamic";

/** The Guard APK is built on the dev machine and committed under `server/apk/`, so it ships with every deploy. */
const apkPath = () => process.env.RUTHLESS_APK_PATH ?? join(/*turbopackIgnore: true*/ process.cwd(), "apk", "ruthless-guard.apk");

const headers = (size: number) => ({
  "Content-Type": "application/vnd.android.package-archive",
  "Content-Length": String(size),
  "Content-Disposition": 'attachment; filename="ruthless-guard.apk"',
  "Cache-Control": "no-cache",
});

/** Public on purpose: a tablet that isn't paired yet has no token to download it with. */
export async function GET() {
  const file = apkPath();
  const info = await stat(file).catch(() => null);
  if (!info?.isFile()) return notFound();
  return new Response(Readable.toWeb(createReadStream(file)) as ReadableStream, { headers: headers(info.size) });
}

export async function HEAD() {
  const info = await stat(apkPath()).catch(() => null);
  if (!info?.isFile()) return new Response(null, { status: 404 });
  return new Response(null, { headers: headers(info.size) });
}
