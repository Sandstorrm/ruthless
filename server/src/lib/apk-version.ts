// Reads the version out of an APK without unpacking it: the `versionCode` on the `<manifest>` element of the binary
// AndroidManifest.xml (spec: Architecture > Agent updates). The Guard's `versionCode` is the repo version.
import { open } from "node:fs/promises";
import { inflateRawSync } from "node:zlib";

const EOCD_SIG = 0x06054b50;
const CENTRAL_SIG = 0x02014b50;
const LOCAL_SIG = 0x04034b50;
const MANIFEST = "AndroidManifest.xml";

type Reader = (offset: number, length: number) => Promise<Buffer>;

/** The bytes of one file inside a zip, found through the central directory at the end. Null when the zip has no such file. */
async function zipEntry(read: Reader, size: number, wanted: string): Promise<Buffer | null> {
  const tailLength = Math.min(size, 0xffff + 22);
  const tail = await read(size - tailLength, tailLength);
  let eocd = -1;
  for (let i = tail.length - 22; i >= 0; i--) if (tail.readUInt32LE(i) === EOCD_SIG) { eocd = i; break; }
  if (eocd < 0) throw new Error("Not a zip file.");
  const entries = tail.readUInt16LE(eocd + 10);
  const dirSize = tail.readUInt32LE(eocd + 12);
  const dirOffset = tail.readUInt32LE(eocd + 16);
  const dir = await read(dirOffset, dirSize);
  let p = 0;
  for (let n = 0; n < entries && p + 46 <= dir.length; n++) {
    if (dir.readUInt32LE(p) !== CENTRAL_SIG) throw new Error("Broken zip directory.");
    const method = dir.readUInt16LE(p + 10);
    const packed = dir.readUInt32LE(p + 20);
    const nameLength = dir.readUInt16LE(p + 28);
    const extraLength = dir.readUInt16LE(p + 30);
    const commentLength = dir.readUInt16LE(p + 32);
    const localOffset = dir.readUInt32LE(p + 42);
    const name = dir.toString("utf8", p + 46, p + 46 + nameLength);
    if (name === wanted) {
      const local = await read(localOffset, 30);
      if (local.readUInt32LE(0) !== LOCAL_SIG) throw new Error("Broken zip entry.");
      const start = localOffset + 30 + local.readUInt16LE(26) + local.readUInt16LE(28);
      const data = await read(start, packed);
      if (method === 0) return data;
      if (method === 8) return inflateRawSync(data);
      throw new Error(`Unsupported zip compression ${method}.`);
    }
    p += 46 + nameLength + extraLength + commentLength;
  }
  return null;
}

/** Decodes the string pool chunk that starts at [at]. */
function stringPool(b: Buffer, at: number): string[] {
  const count = b.readUInt32LE(at + 8);
  const utf8 = (b.readUInt32LE(at + 16) & 0x100) !== 0;
  const stringsStart = at + b.readUInt32LE(at + 20);
  const strings: string[] = [];
  for (let i = 0; i < count; i++) {
    let p = stringsStart + b.readUInt32LE(at + 28 + i * 4);
    if (utf8) {
      p += b.readUInt8(p) & 0x80 ? 2 : 1; // characters, which is not the byte count
      let bytes = b.readUInt8(p++);
      if (bytes & 0x80) bytes = ((bytes & 0x7f) << 8) | b.readUInt8(p++);
      strings.push(b.toString("utf8", p, p + bytes));
    } else {
      let chars = b.readUInt16LE(p);
      p += 2;
      if (chars & 0x8000) { chars = ((chars & 0x7fff) << 16) | b.readUInt16LE(p); p += 2; }
      strings.push(b.toString("utf16le", p, p + chars * 2));
    }
  }
  return strings;
}

const TYPE_STRING_POOL = 0x0001;
const TYPE_START_ELEMENT = 0x0102;
const TYPE_INT_DEC = 0x10;
const TYPE_INT_HEX = 0x11;

/** The `android:versionCode` of the `<manifest>` element in a binary AndroidManifest.xml. */
export function manifestVersionCode(xml: Buffer): number {
  if (xml.length < 8 || xml.readUInt16LE(0) !== 0x0003) throw new Error("Not a binary manifest.");
  let strings: string[] = [];
  let p = xml.readUInt16LE(2);
  while (p + 8 <= xml.length) {
    const type = xml.readUInt16LE(p);
    const size = xml.readUInt32LE(p + 4);
    if (size < 8) break;
    if (type === TYPE_STRING_POOL) strings = stringPool(xml, p);
    if (type === TYPE_START_ELEMENT) {
      const ext = p + 16;
      if (strings[xml.readInt32LE(ext + 4)] !== "manifest") throw new Error("The first element is not <manifest>.");
      const attrStart = ext + xml.readUInt16LE(ext + 8);
      const attrSize = xml.readUInt16LE(ext + 10);
      const attrCount = xml.readUInt16LE(ext + 12);
      for (let i = 0; i < attrCount; i++) {
        const a = attrStart + i * attrSize;
        if (strings[xml.readInt32LE(a + 4)] !== "versionCode") continue;
        const dataType = xml.readUInt8(a + 15);
        if (dataType !== TYPE_INT_DEC && dataType !== TYPE_INT_HEX) throw new Error("versionCode is not a number.");
        return xml.readUInt32LE(a + 16);
      }
      throw new Error("The manifest has no versionCode.");
    }
    p += size;
  }
  throw new Error("No <manifest> element.");
}

/** The versionCode of the APK at [path]. Throws when it is not an APK. */
export async function apkVersionCode(path: string): Promise<number> {
  const file = await open(path, "r");
  try {
    const { size } = await file.stat();
    const read: Reader = async (offset, length) => {
      const buf = Buffer.alloc(length);
      const { bytesRead } = await file.read(buf, 0, length, offset);
      if (bytesRead !== length) throw new Error("The zip is cut short.");
      return buf;
    };
    const xml = await zipEntry(read, size, MANIFEST);
    if (!xml) throw new Error("The APK has no AndroidManifest.xml.");
    return manifestVersionCode(xml);
  } finally {
    await file.close();
  }
}
