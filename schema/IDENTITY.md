# Server identity

A Guard must be able to tell the real Server from something that merely answers at the same address (another machine on
a coffee shop network that took the home subnet's address, a laptop a User set up on purpose). The Server therefore
holds a signing key, the Guard keeps the public half from pairing (it is **pinned**), and the Server proves itself with it.
The server's address is never what is trusted.

OpenAPI cannot express headers that apply to every call, so the rules live here. Kotlin (`android/core`, `GuardApi` and the
live channel) and TypeScript (`server/src/lib/server-key.ts`, `signed.ts`) must behave identically. The vectors in
`testvectors/server-identity.json` are checked by both.

## The key

- ECDSA on curve P-256 with SHA-256. The Server makes the key pair the first time it needs it and keeps it in its
  database (`settings`: `server_key_private`, `server_key_public`), so a copy of the database is the same Server to a Guard.
- The public key travels as **base64 (standard alphabet, with padding) of its DER `SubjectPublicKeyInfo`**. The Guard reads it with
  `KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))`.
- A signature travels as **base64 (standard alphabet, with padding) of its DER encoding** (`SHA256withECDSA` in Java, Node's default).

## What is signed

Every signature is over the UTF-8 bytes of lines joined with `\n` (no trailing newline). The first line is a fixed label so
a signature made for one purpose is never valid for another.

| Purpose | Label | Lines after the label |
|---|---|---|
| An HTTP answer | `ruthless-v1` | the request's nonce, the status code, the answer's body (empty for 204 and 304) |
| A live channel frame | `ruthless-v1-live` | the nonce of the connection's upgrade request, the frame's JSON text |

The nonce is chosen by the Guard for each request, 16 to 64 characters from `A-Za-z0-9_-` (for example 16 random bytes in
base64url). It is what stops an old answer being replayed: a signature is only valid for the request that carried the nonce.

## Calls

**Any request** that carries `X-Ruthless-Nonce: <nonce>` is answered with `X-Ruthless-Signature: <signature>` over
`ruthless-v1`, the nonce, the status and the exact body bytes. A request without the header gets no signature, so Guards
and Docks from before this change keep working. A malformed nonce is ignored (no signature).

The Server signs every `/v1/pair`, `/v1/hello`, `/v1/policy`, `/v1/logs`, `/v1/commands/ack` and `/v1/device/*` answer, error
answers included. `/v1/guard.apk` and `/v1/dock/*` are not signed (the APK is checked against the signing certificate and
the Dock against the checksum the Server writes into its command).

**`GET /v1/hello`** needs no login. Its body is `{"serverKey": "<public key>", "version": <build code>}`.

**The live channel (`GET /v1/live`).** When the upgrade request carries `X-Ruthless-Nonce`, every text frame the Server
sends is `<signature>\n<json>`: the signature over `ruthless-v1-live`, the connection's nonce and the JSON text, a line
feed, then the JSON text of the `LiveMessage` exactly as signed. Without the header the frames are plain JSON as before. Frames
the Guard sends are not signed.

## What a Guard does

1. **Pinned** means the Guard holds `serverKey` for its pairing. Pairing through the QR code, the setup wizard code and the
   Dock all hand it over (`key` in the code, `serverKey` in the Dock commands and `--es key` in the ADB broadcast), and so
   does a `rotate_token`, which replaces it. A Guard paired before this existed has none; it keeps working unpinned and
   **pins the key on its first successful contact** (below). That is trust on first use, the weaker case: a fake Server that
   answers a Guard that has no key yet could plant its own.
2. **Check before any token goes out.** Before the first request that carries `Authorization` (and before opening the live
   channel) to an address, the Guard calls `GET /v1/hello` with a fresh nonce and checks the signature against the
   pinned key. If it does not verify, the address is skipped (as if unreachable) and **no token is sent to it**. The check
   counts for that address on the current network for 2 minutes; a change of the active network (Wi-Fi to Wi-Fi, to
   mobile data) ends it at once.
3. **Check every answer.** With a key, every answer to a request that sent a nonce must carry a signature that verifies,
   whatever its status; otherwise the Guard treats the call as failed (an `IOException`, not an HTTP status). Every live
   frame must verify; one that does not is dropped and the connection is closed.
4. **Unpinned:** the Guard sends the nonce anyway, reads `serverKey` from `/v1/hello` and checks the signature against it. Only
   after the first authenticated call succeeded and its answer verified under that key does it store the key.
5. **A different key later** is not accepted from the network. It only changes through pairing (QR, Dock, wizard) or a Dock's
   `rotate_token`, both of which arrive over a channel the Server did not choose (a person scanning, ADB).
6. **Replays** are stopped by the nonce, since a signature only fits the request that carried it. The Guard adds no rule on
   `bundleVersion` going down: a Server restored from a backup legitimately has lower versions.

## Addresses

The Server keeps an ordered list of addresses (Settings > Server). The first is the one `serverUrl` has always been (the
Dock, the QR codes' primary address, the Dock commands' `serverUrl`); the whole list also travels as `serverUrls`
(and `servers` in the QR code and `--es servers "url1 url2"` in the ADB broadcast, space separated).

A Guard keeps the list from its last pairing or rotation. Each time it needs the Server it tries the addresses in order and
uses the first that answers **and passes the check**. An address that failed in the last 60 seconds is tried last. A
connect timeout of 4 seconds applies to every address but the last one. `http` and `https` may be mixed: a plain `http`
address is protected against a fake Server (no token is sent before it proves itself) but not against someone who relays the
traffic to the real Server, because the token travels in the clear. Use `https` for anything that crosses a network you do
not control.
