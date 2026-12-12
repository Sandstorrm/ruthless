import { readFileSync } from "node:fs";
import { join } from "node:path";
import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { ANSWER_LABEL, ensureServerKey, LIVE_LABEL, NONCE, serverPublicKey, signLines, verifyLines } from "./server-key";

let db: Db;
beforeEach(() => { db = openDb(":memory:"); });

// The same file the Guard's tests read (schema/IDENTITY.md): both sides must agree on what a signature covers.
const vectors = JSON.parse(readFileSync(join(__dirname, "../../../schema/testvectors/server-identity.json"), "utf8")) as {
  publicKey: string; cases: { name: string; label: string; lines: string[]; signature: string; valid: boolean }[];
};

describe("the shared test vectors", () => {
  for (const c of vectors.cases) {
    it(`${c.valid ? "accepts" : "rejects"}: ${c.name}`, () => expect(verifyLines(vectors.publicKey, c.label, c.lines, c.signature)).toBe(c.valid));
  }
});

describe("the Server's key", () => {
  it("is made once and kept", () => {
    const first = ensureServerKey(db);
    expect(ensureServerKey(db)).toBe(first);
    expect(serverPublicKey(db)).toBe(first);
  });

  it("differs between Servers", () => {
    expect(ensureServerKey(openDb(":memory:"))).not.toBe(ensureServerKey(db));
  });

  it("signs what a Guard holding the public key can verify, and nothing else", () => {
    const key = serverPublicKey(db);
    const sig = signLines(db, ANSWER_LABEL, ["n".repeat(16), "200", "{}"]);
    expect(verifyLines(key, ANSWER_LABEL, ["n".repeat(16), "200", "{}"], sig)).toBe(true);
    expect(verifyLines(key, ANSWER_LABEL, ["n".repeat(16), "200", "{ }"], sig)).toBe(false);
    expect(verifyLines(key, LIVE_LABEL, ["n".repeat(16), "200", "{}"], sig)).toBe(false);
    expect(verifyLines(serverPublicKey(openDb(":memory:")), ANSWER_LABEL, ["n".repeat(16), "200", "{}"], sig)).toBe(false);
  });

  it("does not throw on junk", () => {
    expect(verifyLines("not a key", ANSWER_LABEL, [], "x")).toBe(false);
    expect(verifyLines(serverPublicKey(db), ANSWER_LABEL, [], "")).toBe(false);
  });

});

describe("nonces", () => {
  it("are 16 to 64 base64url characters", () => {
    expect(NONCE.test("AAAAAAAAAAAAAAAAAAAAAA")).toBe(true);
    for (const bad of ["", "short", "has space 0123456789", "a".repeat(65), "bad+char/0123456789=="]) expect(NONCE.test(bad), bad).toBe(false);
  });
});
