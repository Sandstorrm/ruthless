import { createHash } from "node:crypto";
import { existsSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { apkSignatureChecksum, certificateChecksum, signingCertificate } from "./apk-signature";
import { apkPath } from "./dock-files";
import { fakeApk } from "./fake-apk.test-util";
const readerOf = (file: Buffer) => async (offset: number, length: number) => file.subarray(offset, offset + length);

describe("signingCertificate", () => {
  it("finds the first certificate in a v2 signing block", async () => {
    const apk = fakeApk(Buffer.from("the certificate"));
    expect((await signingCertificate(readerOf(apk), apk.length)).toString()).toBe("the certificate");
  });

  it("reads a v3 block too", async () => {
    const apk = fakeApk(Buffer.from("v3 cert"), 0xf05368c0);
    expect((await signingCertificate(readerOf(apk), apk.length)).toString()).toBe("v3 cert");
  });

  it("refuses an APK with no signing block, and a file that is not a zip", async () => {
    const eocd = Buffer.alloc(22);
    eocd.writeUInt32LE(0x06054b50, 0);
    const bare = Buffer.concat([Buffer.alloc(40, 1), eocd]);
    await expect(signingCertificate(readerOf(bare), bare.length)).rejects.toThrow("no signing block");
    const junk = Buffer.alloc(100, 1);
    await expect(signingCertificate(readerOf(junk), junk.length)).rejects.toThrow("Not a zip file");
  });

  it("refuses a block that holds neither scheme", async () => {
    const apk = fakeApk(Buffer.from("x"), 0x42726577);
    await expect(signingCertificate(readerOf(apk), apk.length)).rejects.toThrow("no v2 or v3 signature");
  });
});

describe("certificateChecksum", () => {
  it("is the SHA-256 in URL-safe base64 without padding", () => {
    const der = Buffer.from([0xfb, 0xff, 0xfe, 1, 2, 3]);
    const checksum = certificateChecksum(der);
    expect(checksum).toBe(createHash("sha256").update(der).digest("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, ""));
    expect(checksum).toMatch(/^[A-Za-z0-9_-]{43}$/);
  });
});

describe("apkSignatureChecksum", () => {
  it("reads a file on disk", async () => {
    const file = join(mkdtempSync(join(tmpdir(), "apk-")), "x.apk");
    writeFileSync(file, fakeApk(Buffer.from("on disk")));
    expect(await apkSignatureChecksum(file)).toBe(certificateChecksum(Buffer.from("on disk")));
  });

  it.skipIf(!existsSync(apkPath()))("reads the Guard APK on disk, when there is one", async () => {
    expect(await apkSignatureChecksum(apkPath())).toMatch(/^[A-Za-z0-9_-]{43}$/);
  });
});
