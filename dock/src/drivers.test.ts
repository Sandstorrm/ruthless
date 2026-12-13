import { createHash } from "node:crypto";
import { mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { serverDrivers } from "./drivers";

const CODE = "export default { allowed: async () => true, allow: async () => {} };\n";
const sha = createHash("sha256").update(CODE).digest("hex");
const info = { id: "test-maker", sha256: sha, detect: { command: "c", includes: "x" }, manual: "Do it." };

let dir: string;
let asked: string[];
let answers: Record<string, string | null>;
let clock: number;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "dock-drivers-"));
  asked = [];
  clock = 0;
  answers = { "/v1/dock/drivers": JSON.stringify({ drivers: [info] }), "/v1/dock/drivers/test-maker": CODE };
});
afterEach(() => rmSync(dir, { recursive: true, force: true }));

const source = () => serverDrivers("http://s", dir, (async (url: string) => {
  const path = url.replace("http://s", "");
  asked.push(path);
  const body = answers[path];
  return new Response(body ?? "no", { status: body == null ? 404 : 200 });
}) as typeof fetch, () => clock);

describe("serverDrivers", () => {
  it("lists what the Server has and asks again only after a while", async () => {
    const s = source();
    expect(await s.list()).toEqual([info]);
    await s.list();
    expect(asked).toEqual(["/v1/dock/drivers"]);
    clock += 11 * 60_000;
    await s.list();
    expect(asked).toHaveLength(2);
  });

  it("keeps the last list when the Server cannot be asked, across restarts too", async () => {
    const s = source();
    await s.list();
    answers["/v1/dock/drivers"] = null;
    clock += 11 * 60_000;
    expect(await s.list()).toEqual([info]);
    expect(await source().list()).toEqual([info]);
  });

  it("leaves out entries that are not what they should be", async () => {
    answers["/v1/dock/drivers"] = JSON.stringify({ drivers: [{ ...info, id: "../../etc" }, { ...info, sha256: "short" }] });
    expect(await source().list()).toEqual([]);
  });

  it("downloads a driver once, checks it, and keeps it in the data folder", async () => {
    const s = source();
    expect(await (await s.load(info)).allowed({} as never)).toBe(true);
    await s.load(info);
    await source().load(info);
    expect(asked.filter((p) => p.endsWith("test-maker"))).toHaveLength(1);
    expect(readdirSync(join(dir, "drivers"))).toEqual([`test-maker-${sha.slice(0, 16)}.mjs`]);
  });

  it("refuses a file that does not match its checksum, and replaces one that was changed", async () => {
    answers["/v1/dock/drivers/test-maker"] = "export default {};\n";
    await expect(source().load(info)).rejects.toThrow(/checksum/);
    answers["/v1/dock/drivers/test-maker"] = CODE;
    await source().load(info);
    writeFileSync(join(dir, "drivers", `test-maker-${sha.slice(0, 16)}.mjs`), "changed");
    await source().load(info);
    expect(asked.filter((p) => p.endsWith("test-maker"))).toHaveLength(3);
  });
});
