import { spawnSync } from "node:child_process";
import { existsSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync, mkdirSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { extractZip, readZip } from "./zip";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-zip-"));
  dirs.push(d);
  return d;
};

/** Makes a real zip with the system `zip`, as Google's are made, or skips when there is none. */
function makeZip(): Buffer | null {
  if (spawnSync("zip", ["-v"]).status !== 0) return null;
  const dir = tmp();
  mkdirSync(join(dir, "platform-tools", "lib"), { recursive: true });
  writeFileSync(join(dir, "platform-tools", "adb"), "#!/bin/sh\necho adb\n".repeat(200), { mode: 0o755 });
  writeFileSync(join(dir, "platform-tools", "lib", "note.txt"), "hello");
  writeFileSync(join(dir, "platform-tools", "stored.bin"), "x");
  const out = join(dir, "t.zip");
  expect(spawnSync("zip", ["-q", "-r", out, "platform-tools"], { cwd: dir }).status).toBe(0);
  return readFileSync(out);
}

describe("zip", () => {
  it("reads a zip made by zip(1) and keeps the executable bit", () => {
    const zip = makeZip();
    if (!zip) return;
    const entries = readZip(zip);
    expect(entries.map((e) => e.name).sort()).toEqual(["platform-tools/adb", "platform-tools/lib/note.txt", "platform-tools/stored.bin"]);
    expect(entries.find((e) => e.name === "platform-tools/lib/note.txt")!.data.toString()).toBe("hello");
    const dest = tmp();
    extractZip(zip, dest);
    expect(readFileSync(join(dest, "platform-tools", "adb"), "utf8")).toBe("#!/bin/sh\necho adb\n".repeat(200));
    expect(statSync(join(dest, "platform-tools", "adb")).mode & 0o111).toBeTruthy();
    expect(statSync(join(dest, "platform-tools", "lib", "note.txt")).mode & 0o111).toBeFalsy();
  });

  it("refuses a name that climbs out of the folder", () => {
    // A zip with one stored file called ../evil, written by hand.
    const name = Buffer.from("../evil");
    const data = Buffer.from("x");
    const local = Buffer.alloc(30); local.writeUInt32LE(0x04034b50, 0); local.writeUInt16LE(name.length, 26);
    const central = Buffer.alloc(46); central.writeUInt32LE(0x02014b50, 0); central.writeUInt32LE(data.length, 20); central.writeUInt32LE(data.length, 24); central.writeUInt16LE(name.length, 28); central.writeUInt32LE(0, 42);
    const cdOffset = local.length + name.length + data.length;
    const eocd = Buffer.alloc(22); eocd.writeUInt32LE(0x06054b50, 0); eocd.writeUInt16LE(1, 8); eocd.writeUInt16LE(1, 10); eocd.writeUInt32LE(central.length + name.length, 12); eocd.writeUInt32LE(cdOffset, 16);
    const zip = Buffer.concat([local, name, data, central, name, eocd]);
    const dest = tmp();
    expect(() => extractZip(zip, join(dest, "in"))).toThrow(/outside/);
    expect(existsSync(join(dest, "evil"))).toBe(false);
  });

  it("says so when it is not a zip", () => {
    expect(() => readZip(Buffer.from("not a zip at all, really not"))).toThrow(/Not a zip/);
  });
});
