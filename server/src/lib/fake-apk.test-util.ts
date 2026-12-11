// A tiny stand-in for a signed APK, for tests that must not depend on the real Guard APK (it is not in git).

const u32 = (n: number) => { const b = Buffer.alloc(4); b.writeUInt32LE(n); return b; };
const u64 = (n: number) => { const b = Buffer.alloc(8); b.writeBigUInt64LE(BigInt(n)); return b; };
const lp = (b: Buffer) => Buffer.concat([u32(b.length), b]);

/** A zip with no files and a signing block holding one signer with [cert], under the given scheme id. */
export function fakeApk(cert: Buffer, id = 0x7109871a): Buffer {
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
