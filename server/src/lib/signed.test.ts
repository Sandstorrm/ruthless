import { beforeEach, describe, expect, it, vi } from "vitest";
import { openDb, type Db } from "@/db";
import { ANSWER_LABEL, serverPublicKey, verifyLines } from "./server-key";

let db: Db;
vi.mock("@/db", async (orig) => ({ ...(await orig<typeof import("@/db")>()), getDb: () => db }));

const { signed, SIGNATURE_HEADER } = await import("./signed");
const nonce = "AAAAAAAAAAAAAAAAAAAAAA";
const ask = (headers: Record<string, string> = {}) => new Request("http://x/v1/policy", { headers });

beforeEach(() => { db = openDb(":memory:"); });

describe("signed", () => {
  it("signs the nonce, the status and the body when asked", async () => {
    const res = await signed(() => Response.json({ ok: true }, { status: 200 }))(ask({ "x-ruthless-nonce": nonce }));
    const body = await res.text();
    expect(body).toBe('{"ok":true}');
    expect(verifyLines(serverPublicKey(db), ANSWER_LABEL, [nonce, "200", body], res.headers.get(SIGNATURE_HEADER)!)).toBe(true);
  });

  it("signs an empty body for 204 and 304", async () => {
    for (const status of [204, 304]) {
      const res = await signed(() => new Response(null, { status }))(ask({ "x-ruthless-nonce": nonce }));
      expect(res.status).toBe(status);
      expect(verifyLines(serverPublicKey(db), ANSWER_LABEL, [nonce, String(status), ""], res.headers.get(SIGNATURE_HEADER)!)).toBe(true);
    }
  });

  it("signs error answers too", async () => {
    const res = await signed(() => Response.json({ error: "unauthorized" }, { status: 401 }))(ask({ "x-ruthless-nonce": nonce }));
    expect(res.status).toBe(401);
    expect(verifyLines(serverPublicKey(db), ANSWER_LABEL, [nonce, "401", await res.text()], res.headers.get(SIGNATURE_HEADER)!)).toBe(true);
  });

  it("binds the signature to the request's nonce", async () => {
    const res = await signed(() => Response.json({}))(ask({ "x-ruthless-nonce": nonce }));
    expect(verifyLines(serverPublicKey(db), ANSWER_LABEL, ["BBBBBBBBBBBBBBBBBBBBBB", "200", await res.text()], res.headers.get(SIGNATURE_HEADER)!)).toBe(false);
  });

  it("leaves a request without a good nonce alone", async () => {
    for (const headers of [{} as Record<string, string>, { "x-ruthless-nonce": "short" }]) {
      const res = await signed(() => Response.json({ a: 1 }))(ask(headers));
      expect(res.headers.get(SIGNATURE_HEADER)).toBeNull();
      expect(await res.json()).toEqual({ a: 1 });
    }
  });

  it("keeps the handler's other headers", async () => {
    const res = await signed(() => Response.json({}, { headers: { "Cache-Control": "no-store" } }))(ask({ "x-ruthless-nonce": nonce }));
    expect(res.headers.get("cache-control")).toBe("no-store");
  });
});
