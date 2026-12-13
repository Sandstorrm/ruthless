import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { driverFile, driverList } from "./dock-drivers";

const driver = { id: "test-maker", sha256: "a".repeat(64), detect: { command: "c", includes: "x" }, manual: "Do it." };
let dir: string;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "drivers-"));
  process.env.RUTHLESS_DRIVERS_PATH = dir;
});
afterEach(() => {
  delete process.env.RUTHLESS_DRIVERS_PATH;
  rmSync(dir, { recursive: true, force: true });
});

describe("Dock drivers", () => {
  it("hands out nothing from a build without them", async () => {
    expect(await driverList()).toEqual([]);
    expect(await driverFile("test-maker")).toBeNull();
  });

  it("lists them and gives the file of a listed one only", async () => {
    writeFileSync(join(dir, "index.json"), JSON.stringify({ drivers: [driver] }));
    writeFileSync(join(dir, "test-maker.mjs"), "export default {};\n");
    writeFileSync(join(dir, "secret.mjs"), "no\n");
    expect(await driverList()).toEqual([driver]);
    expect((await driverFile("test-maker"))?.size).toBe(19);
    expect(await driverFile("secret")).toBeNull();
    expect(await driverFile("../secret")).toBeNull();
  });
});
