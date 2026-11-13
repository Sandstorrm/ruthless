import { existsSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { apkVersionCode, manifestVersionCode } from "./apk-version";
import { apkPath } from "./dock-files";

describe("apkVersionCode", () => {
  it.skipIf(!existsSync(apkPath()))("reads the version of the committed Guard APK", async () => {
    const v = await apkVersionCode(apkPath());
    expect(Number.isInteger(v)).toBe(true);
    expect(v).toBeGreaterThan(0);
  });

  it("refuses a file that is not an APK", async () => {
    const file = join(mkdtempSync(join(tmpdir(), "apk-")), "x.apk");
    writeFileSync(file, Buffer.alloc(100, 1));
    await expect(apkVersionCode(file)).rejects.toThrow("Not a zip file");
  });

  it("refuses a manifest that is not binary XML", () => {
    expect(() => manifestVersionCode(Buffer.from("<manifest/>"))).toThrow("Not a binary manifest");
  });
});
