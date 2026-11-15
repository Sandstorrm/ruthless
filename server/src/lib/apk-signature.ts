// Reads the signing certificate out of an APK without unpacking it, for the setup wizard QR code: Android checks the
// downloaded Guard against the SHA-256 of that certificate (`PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM`, URL-safe
// base64). The certificate sits in the APK Signing Block (v2 or v3), just before the zip's central directory.
import { createHash } from "node:crypto";
import { open, stat } from "node:fs/promises";

const EOCD_SIG = 0x06054b50;
const BLOCK_MAGIC = "APK Sig Block 42";
const ID_V2 = 0x7109871a;
const ID_V3 = 0xf05368c0;

type Reader = (offset: number, length: number) => Promise<Buffer>;

/** Where the zip's central directory starts. */
async function centralDirectoryOffset(read: Reader, size: number): Promise<number> {
  const tailLength = Math.min(size, 0xffff + 22);
  const tail = await read(size - tailLength, tailLength);
  for (let i = tail.length - 22; i >= 0; i--) if (tail.readUInt32LE(i) === EOCD_SIG) return tail.readUInt32LE(i + 16);
  throw new Error("Not a zip file.");
}

/** A uint32-length-prefixed chunk at [at]: where its bytes start and end. */
function chunk(b: Buffer, at: number): { start: number; end: number } {
  if (at + 4 > b.length) throw new Error("Broken signing block.");
  const start = at + 4;
  const end = start + b.readUInt32LE(at);
  if (end > b.length) throw new Error("Broken signing block.");
  return { start, end };
}

/** The first signer's certificate (DER) from a v2 or v3 signature block value: signers, signer, signed data, then its certificates. */
function firstCertificate(value: Buffer): Buffer {
  const signers = chunk(value, 0);
  const signer = chunk(value, signers.start);
  const signedData = chunk(value, signer.start);
  const digests = chunk(value, signedData.start);
  const certificates = chunk(value, digests.end);
  const cert = chunk(value, certificates.start);
  return value.subarray(cert.start, cert.end);
}

/** The DER bytes of the certificate an APK is signed with. Throws when the APK has no v2 or v3 signature. */
export async function signingCertificate(read: Reader, size: number): Promise<Buffer> {
  const dir = await centralDirectoryOffset(read, size);
  if (dir < 32) throw new Error("The APK has no signing block.");
  const footer = await read(dir - 24, 24);
  if (footer.toString("latin1", 8) !== BLOCK_MAGIC) throw new Error("The APK has no signing block.");
  const blockSize = Number(footer.readBigUInt64LE(0)); // Everything after the first size field, up to and including the magic.
  const start = dir - blockSize - 8;
  if (start < 0) throw new Error("Broken signing block.");
  const pairs = await read(start + 8, blockSize - 24);
  let wanted: Buffer | null = null;
  for (let p = 0; p + 12 <= pairs.length; ) {
    const length = Number(pairs.readBigUInt64LE(p));
    const id = pairs.readUInt32LE(p + 8);
    if (length < 4 || p + 8 + length > pairs.length) throw new Error("Broken signing block.");
    const value = pairs.subarray(p + 12, p + 8 + length);
    if (id === ID_V3 || (id === ID_V2 && !wanted)) wanted = value;
    p += 8 + length;
  }
  if (!wanted) throw new Error("The APK has no v2 or v3 signature.");
  return firstCertificate(wanted);
}

/** The SHA-256 of a certificate in the form the setup wizard wants: URL-safe base64 with no padding. */
export const certificateChecksum = (der: Buffer) => createHash("sha256").update(der).digest("base64url");

const cache = new Map<string, { key: string; checksum: string }>();

/** The signature checksum for the APK at [path]. Read again only when the file changes. Throws when it is not a signed APK. */
export async function apkSignatureChecksum(path: string): Promise<string> {
  const s = await stat(path);
  const key = `${s.size}:${s.mtimeMs}`;
  const hit = cache.get(path);
  if (hit?.key === key) return hit.checksum;
  const file = await open(path, "r");
  try {
    const read: Reader = async (offset, length) => {
      const buf = Buffer.alloc(length);
      const { bytesRead } = await file.read(buf, 0, length, offset);
      if (bytesRead !== length) throw new Error("The APK is cut short.");
      return buf;
    };
    const checksum = certificateChecksum(await signingCertificate(read, s.size));
    cache.set(path, { key, checksum });
    return checksum;
  } finally {
    await file.close();
  }
}
