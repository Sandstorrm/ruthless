import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { GET, HEAD } from "./route";

const dirs: string[] = [];
afterEach(() => {
  delete process.env.RUTHLESS_APK_PATH;
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});

function apkAt(bytes: Buffer): string {
  const dir = mkdtempSync(join(tmpdir(), "guard-apk-"));
  dirs.push(dir);
  const file = join(dir, "g.apk");
  writeFileSync(file, bytes);
  return file;
}

describe("GET /v1/guard.apk", () => {
  it("serves the file as it is, with no login", async () => {
    const bytes = Buffer.from([0x50, 0x4b, 3, 4, 1, 2, 3, 4]);
    process.env.RUTHLESS_APK_PATH = apkAt(bytes);
    const res = await GET();
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toBe("application/vnd.android.package-archive");
    expect(res.headers.get("content-length")).toBe(String(bytes.length));
    expect(Buffer.from(await res.arrayBuffer())).toEqual(bytes);
  });

  it("answers 404 when no APK is on the server", async () => {
    process.env.RUTHLESS_APK_PATH = join(tmpdir(), "no-such-guard.apk");
    expect((await GET()).status).toBe(404);
    expect((await HEAD()).status).toBe(404);
  });
});
