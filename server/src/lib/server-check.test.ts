import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { getServerUrls, setServerUrls } from "./server-addresses";
import { adoptAddress, checkAddress } from "./server-check";
import { ANSWER_LABEL, serverPublicKey, signLines } from "./server-key";

let db: Db;
const servers: Server[] = [];
beforeEach(() => { db = openDb(":memory:"); });
afterEach(async () => { await Promise.all(servers.splice(0).map((s) => new Promise((r) => s.close(r)))); });

async function serve(handler: Parameters<typeof createServer>[1]): Promise<string> {
  const s = createServer(handler);
  servers.push(s);
  await new Promise<void>((r) => s.listen(0, "127.0.0.1", r));
  return `http://127.0.0.1:${(s.address() as AddressInfo).port}`;
}

/** A stand-in for a Server that signs `/v1/hello` with the key of [signer]. */
const hello = (signer: Db) => (req: import("node:http").IncomingMessage, res: import("node:http").ServerResponse) => {
  const nonce = String(req.headers["x-ruthless-nonce"]);
  const body = JSON.stringify({ serverKey: serverPublicKey(signer), version: 1 });
  res.writeHead(200, { "Content-Type": "application/json", "X-Ruthless-Signature": signLines(signer, ANSWER_LABEL, [nonce, "200", body]) }).end(body);
};

describe("checkAddress", () => {
  it("says an address answers as this Server when the signature verifies", async () => {
    const r = await checkAddress(db, await serve(hello(db)));
    expect(r).toMatchObject({ result: "ok" });
  });

  it("says it is another Server when a different key signed the answer", async () => {
    expect(await checkAddress(db, await serve(hello(openDb(":memory:"))))).toMatchObject({ result: "other_server" });
  });

  it("says it is not this Server when the answer is unsigned", async () => {
    expect(await checkAddress(db, await serve((_q, res) => { res.writeHead(200).end("{}"); }))).toMatchObject({ result: "other_server" });
  });

  it("reports an error status", async () => {
    expect(await checkAddress(db, await serve((_q, res) => { res.writeHead(404).end(); }))).toEqual({ result: "bad_answer", status: 404 });
  });

  it("does not follow a redirect", async () => {
    expect(await checkAddress(db, await serve((_q, res) => { res.writeHead(302, { Location: "http://127.0.0.1:1/" }).end(); }))).toEqual({ result: "bad_answer", status: 302 });
  });

  it("says why an address cannot be reached", async () => {
    const url = await serve(hello(db));
    await Promise.all(servers.splice(0).map((s) => new Promise((r) => s.close(r))));
    expect(await checkAddress(db, url)).toEqual({ result: "unreachable", reason: expect.stringMatching(/refused/) });
  });

  it("gives up on an address that never answers", async () => {
    const stuck: typeof fetch = () => Promise.reject(new DOMException("timed out", "TimeoutError"));
    expect(await checkAddress(db, "http://192.0.2.1:5377", stuck)).toEqual({ result: "unreachable", reason: expect.stringMatching(/no answer within/) });
  });
});

describe("adoptAddress", () => {
  const LAN = "http://192.168.1.10:5377";
  /** A fetch that reaches [to] when asked for the LAN address. */
  const via = (to: string): typeof fetch => (input, init) => fetch(String(input).replace(LAN, to), init);

  it("saves the address the panel is open on when it answers as this Server", async () => {
    expect(await adoptAddress(db, LAN, via(await serve(hello(db))))).toBe(true);
    expect(getServerUrls(db)).toEqual([LAN]);
  });

  it("saves nothing when another Server answers there", async () => {
    expect(await adoptAddress(db, LAN, via(await serve(hello(openDb(":memory:")))))).toBe(false);
    expect(getServerUrls(db)).toEqual([]);
  });

  it("never saves an address that only works on this machine", async () => {
    expect(await adoptAddress(db, await serve(hello(db)))).toBe(false);
    expect(getServerUrls(db)).toEqual([]);
  });

  it("leaves a saved address alone", async () => {
    setServerUrls(db, ["https://ruthless.example.com"]);
    expect(await adoptAddress(db, LAN, via(await serve(hello(db))))).toBe(false);
    expect(getServerUrls(db)).toEqual(["https://ruthless.example.com"]);
  });

  it("does not bring back a list that was cleared", async () => {
    setServerUrls(db, []);
    expect(await adoptAddress(db, LAN, via(await serve(hello(db))))).toBe(false);
    expect(getServerUrls(db)).toEqual([]);
  });
});
