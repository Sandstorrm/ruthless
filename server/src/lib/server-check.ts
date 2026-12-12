// "Check" in Settings > Server: asks an address for `/v1/hello` the way a Guard does and says whether it answers and whether the
// answer is signed by this Server's key. It is made by the Server, so it shows what the Server can reach, which is not always what a
// tablet on another network can (an address that only works from outside may fail here, behind the same router).
import { randomBytes } from "node:crypto";
import type { Db } from "@/db";
import { serverUrlsChosen, setServerUrls } from "./server-addresses";
import { ANSWER_LABEL, serverPublicKey, verifyLines } from "./server-key";
import { isLoopback } from "./server-url";

export type AddressCheck =
  | { result: "ok"; ms: number }
  | { result: "other_server"; ms: number }
  | { result: "bad_answer"; status: number }
  | { result: "unreachable"; reason: string };

const TIMEOUT_MS = 5_000;

/** Turns what fetch throws into a short reason a person can act on. */
function reasonOf(e: unknown): string {
  const code = (e as { cause?: { code?: string } })?.cause?.code;
  if (e instanceof DOMException && (e.name === "TimeoutError" || e.name === "AbortError")) return `no answer within ${TIMEOUT_MS / 1000} seconds`;
  switch (code) {
    case "ECONNREFUSED": return "the connection was refused (nothing listens on that port)";
    case "ENOTFOUND": case "EAI_AGAIN": return "the name could not be found";
    case "EHOSTUNREACH": case "ENETUNREACH": return "no route to that address";
    case "ETIMEDOUT": case "UND_ERR_CONNECT_TIMEOUT": return "the connection timed out";
    case "CERT_HAS_EXPIRED": return "its certificate has expired";
    case "DEPTH_ZERO_SELF_SIGNED_CERT": case "SELF_SIGNED_CERT_IN_CHAIN": case "UNABLE_TO_VERIFY_LEAF_SIGNATURE": return "its certificate is not trusted";
    case "ERR_TLS_CERT_ALTNAME_INVALID": return "its certificate is for another name";
  }
  return code ? `it failed (${code})` : "it could not be reached";
}

/** [url] is an address as `parseServerUrl` leaves it. Redirects are not followed and the body is only read to check the signature. */
export async function checkAddress(db: Db, url: string, fetchFn: typeof fetch = fetch): Promise<AddressCheck> {
  const nonce = randomBytes(16).toString("base64url");
  const started = Date.now();
  try {
    const res = await fetchFn(`${url}/v1/hello`, { headers: { "X-Ruthless-Nonce": nonce }, redirect: "manual", signal: AbortSignal.timeout(TIMEOUT_MS) });
    const body = await res.text();
    const ms = Date.now() - started;
    const signature = res.headers.get("x-ruthless-signature");
    if (signature && verifyLines(serverPublicKey(db), ANSWER_LABEL, [nonce, String(res.status), body], signature)) return { result: "ok", ms };
    // It answered, but not as this Server: some other program, another Ruthless Server, or a build too old to sign.
    return res.status >= 300 ? { result: "bad_answer", status: res.status } : { result: "other_server", ms };
  } catch (e) {
    return { result: "unreachable", reason: reasonOf(e) };
  }
}

/**
 * Saves [url], the address the panel was opened on, as the first Server URL, so a new Server needs no visit to Settings.
 * Only while none was ever chosen, never one that only works on this machine, and only if it answers as this Server.
 */
export async function adoptAddress(db: Db, url: string, fetchFn: typeof fetch = fetch): Promise<boolean> {
  if (serverUrlsChosen(db) || isLoopback(url)) return false;
  if ((await checkAddress(db, url, fetchFn)).result !== "ok") return false;
  if (serverUrlsChosen(db)) return false; // Saved by hand while the check ran.
  setServerUrls(db, [url]);
  return true;
}
