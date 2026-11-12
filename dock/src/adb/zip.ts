// A small zip reader, so the Dock can unpack Google's platform-tools without needing `unzip` on the computer.
// Handles the two methods that zip files use in practice: stored and deflate.
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, join, resolve, sep } from "node:path";
import { inflateRawSync } from "node:zlib";

const EOCD = 0x06054b50;
const CENTRAL = 0x02014b50;
const LOCAL = 0x04034b50;

export interface ZipEntry {
  name: string;
  /** Unix permission bits, when the archive was made on a system that records them. */
  mode?: number;
  data: Buffer;
}

export function readZip(buf: Buffer): ZipEntry[] {
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 0xffff); i--) {
    if (buf.readUInt32LE(i) === EOCD) {
      eocd = i;
      break;
    }
  }
  if (eocd < 0) throw new Error("Not a zip file.");
  const count = buf.readUInt16LE(eocd + 10);
  let p = buf.readUInt32LE(eocd + 16);
  const entries: ZipEntry[] = [];
  for (let n = 0; n < count; n++) {
    if (buf.readUInt32LE(p) !== CENTRAL) throw new Error("The zip file is damaged.");
    const madeBy = buf.readUInt16LE(p + 4);
    const method = buf.readUInt16LE(p + 10);
    const compressed = buf.readUInt32LE(p + 20);
    const nameLen = buf.readUInt16LE(p + 28);
    const extraLen = buf.readUInt16LE(p + 30);
    const commentLen = buf.readUInt16LE(p + 32);
    const external = buf.readUInt32LE(p + 38);
    const localAt = buf.readUInt32LE(p + 42);
    const name = buf.toString("utf8", p + 46, p + 46 + nameLen);
    p += 46 + nameLen + extraLen + commentLen;
    if (name.endsWith("/")) continue;
    if (buf.readUInt32LE(localAt) !== LOCAL) throw new Error("The zip file is damaged.");
    const dataAt = localAt + 30 + buf.readUInt16LE(localAt + 26) + buf.readUInt16LE(localAt + 28);
    const raw = buf.subarray(dataAt, dataAt + compressed);
    if (method !== 0 && method !== 8) throw new Error(`Unsupported zip method ${method} for ${name}.`);
    entries.push({ name, mode: madeBy >> 8 === 3 ? (external >>> 16) & 0o7777 : undefined, data: method === 0 ? Buffer.from(raw) : inflateRawSync(raw) });
  }
  return entries;
}

/** Writes the archive's files under `dest`. Refuses names that would land outside it. */
export function extractZip(buf: Buffer, dest: string): string[] {
  const root = resolve(dest);
  const written: string[] = [];
  for (const e of readZip(buf)) {
    const target = resolve(join(root, e.name));
    if (target !== root && !target.startsWith(root + sep)) throw new Error(`The zip file has a file outside its folder: ${e.name}`);
    mkdirSync(dirname(target), { recursive: true });
    writeFileSync(target, e.data, { mode: e.mode && e.mode & 0o111 ? 0o755 : 0o644 });
    written.push(target);
  }
  return written;
}
