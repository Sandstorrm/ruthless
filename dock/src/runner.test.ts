import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import type { Command } from "./api";
import { BadParams, CommandRunner, readPairParams, readRotateParams, readSetupParams, readTypeEmailParams, readTypePasswordParams, readUpdateParams } from "./runner";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const ledger = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-runner-"));
  dirs.push(d);
  return join(d, "acks.json");
};
const cmd = (over: Partial<Command> = {}): Command => ({ id: "c1", type: "setup_tablet", issuedAt: 1, ...over });

describe("CommandRunner", () => {
  it("runs a command once and answers a repeat with the first ack", async () => {
    let runs = 0;
    const r = new CommandRunner({ setup_tablet: async () => `ran ${++runs}` }, ledger(), () => 100);
    expect(await r.run(cmd())).toEqual({ commandId: "c1", status: "done", detail: "ran 1", ackedAt: 100 });
    expect(await r.run(cmd())).toMatchObject({ detail: "ran 1" });
    expect(runs).toBe(1);
  });

  it("runs it once even when it is sent again while it is still running", async () => {
    let runs = 0;
    let release!: () => void;
    const r = new CommandRunner({ setup_tablet: () => { runs++; return new Promise<void>((res) => { release = res; }); } }, ledger());
    const first = r.run(cmd());
    const second = r.run(cmd());
    release();
    expect((await first).status).toBe("done");
    expect(await second).toEqual(await first);
    expect(runs).toBe(1);
  });

  it("remembers across a restart", async () => {
    const file = ledger();
    await new CommandRunner({ setup_tablet: async () => "first" }, file).run(cmd());
    const again = await new CommandRunner({ setup_tablet: async () => "second" }, file).run(cmd());
    expect(again.detail).toBe("first");
  });

  it("rejects what it does not know, expires what is late, and fails what throws", async () => {
    const r = new CommandRunner({ setup_tablet: async () => { throw new Error("no accounts please"); } }, ledger(), () => 1000);
    expect(await r.run(cmd({ id: "a", type: "find_it" }))).toMatchObject({ status: "rejected" });
    expect(await r.run(cmd({ id: "b", expiresAt: 1000 }))).toMatchObject({ status: "expired" });
    expect(await r.run(cmd({ id: "c" }))).toMatchObject({ status: "failed", detail: "no accounts please" });
  });

  it("rejects bad parameters", async () => {
    const r = new CommandRunner({ setup_tablet: async (p) => void readSetupParams(p) }, ledger());
    expect(await r.run(cmd({ params: { serial: "x" } }))).toMatchObject({ status: "rejected" });
    expect(() => readSetupParams({ serial: "s", serverUrl: "u", apkUrl: "a", apkSha256: "nothex", pairingToken: "t" })).toThrow(BadParams);
  });
});

describe("the Server's addresses and key in pair and rotate commands", () => {
  const pair = { serial: "S", serverUrl: "http://a.example", pairingToken: "t" };
  const rotate = { serial: "S", serverUrl: "http://a.example", deviceToken: "t" };
  const extra = { serverUrls: ["http://a.example", "https://b.example", 7, "javascript:x"], serverKey: "MFkw+/AQ==" };

  it("are read when present, keeping only usable addresses", () => {
    expect(readPairParams({ ...pair, ...extra })).toMatchObject({ serverUrls: ["http://a.example", "https://b.example"], serverKey: "MFkw+/AQ==" });
    expect(readRotateParams({ ...rotate, ...extra })).toMatchObject({ serverUrls: ["http://a.example", "https://b.example"], serverKey: "MFkw+/AQ==" });
    expect(readSetupParams({ ...pair, ...extra, apkUrl: "http://a.example/v1/guard.apk", apkSha256: "a".repeat(64) })).toMatchObject({ serverKey: "MFkw+/AQ==" });
  });

  it("are left out when the Server did not send them", () => {
    expect(readPairParams(pair)).not.toHaveProperty("serverKey");
    expect(readRotateParams(rotate)).not.toHaveProperty("serverUrls");
  });

  it("refuse a key that is not base64, since it ends up in a shell command", () => {
    expect(() => readRotateParams({ ...rotate, serverKey: "x'; reboot #" })).toThrow(/public key/);
  });
});

describe("readTypePasswordParams", () => {
  it("takes a serial and a typeable password", () => {
    expect(readTypePasswordParams({ serial: "T1", password: "p@ss w0rd %s" })).toEqual({ serial: "T1", password: "p@ss w0rd %s" });
  });

  it("rejects a missing field and a character adb cannot type, without repeating the password", () => {
    expect(() => readTypePasswordParams({ serial: "T1" })).toThrow(BadParams);
    expect(() => readTypePasswordParams({ password: "x" })).toThrow(BadParams);
    expect(() => readTypePasswordParams({ serial: "T1", password: "pässword" })).toThrow(/cannot be typed/);
    try {
      readTypePasswordParams({ serial: "T1", password: "pässword" });
    } catch (e) {
      expect((e as Error).message).not.toContain("pässword");
    }
  });
});

describe("readTypeEmailParams", () => {
  it("takes a serial and an email of printable ASCII", () => {
    expect(readTypeEmailParams({ serial: "T1", email: "family+play@example.com" })).toEqual({ serial: "T1", email: "family+play@example.com" });
  });

  it("rejects a missing field, a space, and a character adb cannot type", () => {
    expect(() => readTypeEmailParams({ serial: "T1" })).toThrow(BadParams);
    expect(() => readTypeEmailParams({ email: "a@b.c" })).toThrow(BadParams);
    expect(() => readTypeEmailParams({ serial: "T1", email: "a b@example.com" })).toThrow(/cannot be typed/);
    expect(() => readTypeEmailParams({ serial: "T1", email: "é@example.com" })).toThrow(/cannot be typed/);
  });
});

describe("readUpdateParams", () => {
  const ok = { serial: "T1", version: 35, apkUrl: "http://s/v1/guard.apk", apkSha256: "a".repeat(64) };
  it("takes a serial, a version, a URL and a SHA-256", () => {
    expect(readUpdateParams(ok)).toEqual(ok);
  });
  it("rejects a missing field, a version that is not a whole number, and a bad hash", () => {
    expect(() => readUpdateParams({ ...ok, serial: undefined })).toThrow(BadParams);
    expect(() => readUpdateParams({ ...ok, version: "35" })).toThrow(BadParams);
    expect(() => readUpdateParams({ ...ok, version: 0 })).toThrow(BadParams);
    expect(() => readUpdateParams({ ...ok, apkSha256: "xyz" })).toThrow(/SHA-256/);
  });
});
