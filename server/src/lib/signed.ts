// Signs the answers a Guard asked to have signed (schema/IDENTITY.md). A request with `X-Ruthless-Nonce` gets
// `X-Ruthless-Signature` over the nonce, the status and the body, so the Guard knows the answer came from this Server and
// belongs to that request. A request without the header is answered as before, which keeps Guards from before this working.
import { getDb } from "@/db";
import { ANSWER_LABEL, NONCE, signLines } from "./server-key";

export const NONCE_HEADER = "x-ruthless-nonce";
export const SIGNATURE_HEADER = "X-Ruthless-Signature";

type Handler = (req: Request) => Response | Promise<Response>;

/** Wraps a route handler of `/v1` so its answers are signed when the request asks for it. */
export function signed(handler: Handler): Handler {
  return async (req) => {
    const res = await handler(req);
    const nonce = req.headers.get(NONCE_HEADER);
    if (!nonce || !NONCE.test(nonce)) return res;
    const body = res.status === 204 || res.status === 304 ? "" : await res.text();
    const headers = new Headers(res.headers);
    headers.delete("content-length");
    headers.set(SIGNATURE_HEADER, signLines(getDb(), ANSWER_LABEL, [nonce, String(res.status), body]));
    return new Response(res.status === 204 || res.status === 304 ? null : body, { status: res.status, statusText: res.statusText, headers });
  };
}
