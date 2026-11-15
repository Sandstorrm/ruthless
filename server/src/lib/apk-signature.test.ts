import { createHash } from "node:crypto";
import { existsSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { apkSignatureChecksum, certificateChecksum, signingCertificate } from "./apk-signature";
import { apkPath } from "./dock-files";

const u32 = (n: number) => { const b = Buffer.alloc(4); b.writeUInt32LE(n); return b; };
const u64 = (n: number) => { const b = Buffer.alloc(8); b.writeBigUInt64LE(BigInt(n)); return b; };
const lp = (b: Buffer) => Buffer.concat([u32(b.length), b]);

/** A zip with no files and a signing block holding one signer with [cert], under the given scheme id. */
function fakeApk(cert: Buffer, id = 0x7109871a): Buffer {
  const signedData = Buffer.concat([lp(Buffer.alloc(0)), lp(lp(cert)), lp(Buffer.alloc(0))]);
  const signer = Buffer.concat([lp(signedData), lp(Buffer.alloc(0)), lp(Buffer.alloc(0))]);
  const value = lp(lp(signer));
  const pair = Buffer.concat([u64(4 + value.length), u32(id), value]);
  const size = pair.length + 24;
  const block = Buffer.concat([u64(size), pair, u64(size), Buffer.from("APK Sig Block 42", "latin1")]);
  const junk = Buffer.alloc(10, 7); // Stands in for the zip's file entries.
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt32LE(junk.length + block.length, 16); // The central directory starts right after the block (and is empty).
  return Buffer.concat([junk, block, eocd]);
}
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

  it.skipIf(!existsSync(apkPath()))("reads the committed Guard APK", async () => {
    expect(await apkSignatureChecksum(apkPath())).toMatch(/^[A-Za-z0-9_-]{43}$/);
  });
});
