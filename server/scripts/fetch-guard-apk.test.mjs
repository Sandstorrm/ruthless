import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { mkdtempSync, readFileSync, writeFileSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { ensureApk } from "./fetch-guard-apk.mjs";

const bytes = Buffer.from("not really an apk");
const sha = createHash("sha256").update(bytes).digest("hex");
const setup = (over = {}) => {
  const dir = mkdtempSync(join(tmpdir(), "guard-pin-"));
  const pinPath = join(dir, "guard.json");
  writeFileSync(pinPath, JSON.stringify({ code: 78, sha256: sha, url: "https://example.com/ruthless-guard.apk", ...over }));
  return { pinPath, dest: join(dir, "ruthless-guard.apk") };
};
const serve = (body, status = 200) => async () => new Response(body, { status });

test("downloads the pinned file and writes it", async () => {
  const t = setup();
  assert.equal(await ensureApk({ ...t, fetchFn: serve(bytes) }), "downloaded");
  assert.deepEqual(readFileSync(t.dest), bytes);
});

test("keeps a file that already matches, without a download", async () => {
  const t = setup();
  writeFileSync(t.dest, bytes);
  const fetchFn = async () => { throw new Error("must not download"); };
  assert.equal(await ensureApk({ ...t, fetchFn }), "kept");
});

test("replaces a local file that is not the pinned one", async () => {
  const t = setup();
  writeFileSync(t.dest, "a local debug build");
  assert.equal(await ensureApk({ ...t, fetchFn: serve(bytes) }), "downloaded");
  assert.deepEqual(readFileSync(t.dest), bytes);
});

test("refuses a download with another hash and writes nothing", async () => {
  const t = setup();
  await assert.rejects(ensureApk({ ...t, fetchFn: serve("something else") }), /pins/);
  assert.equal(existsSync(t.dest), false);
});

test("fails on an HTTP error", async () => {
  const t = setup();
  await assert.rejects(ensureApk({ ...t, fetchFn: serve("nope", 404) }), /404/);
});

test("rejects a pin file that does not read", async () => {
  await assert.rejects(ensureApk({ ...setup({ sha256: "abc" }), fetchFn: serve(bytes) }), /must hold/);
  await assert.rejects(ensureApk({ ...setup({ url: "http://insecure/x" }), fetchFn: serve(bytes) }), /must hold/);
});
