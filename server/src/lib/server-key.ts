// The Server's identity (schema/IDENTITY.md): an ECDSA P-256 key pair the Server makes the first time it needs it. Guards pin the
// public half at pairing and check that what they are told is signed by it, so a machine that only answers at the Server's address
// can neither collect a token nor change a tablet's policy.
import { createPrivateKey, createPublicKey, generateKeyPairSync, sign, verify, type KeyObject } from "node:crypto";
import type { Db } from "@/db";
import { getSetting, setSetting } from "./settings";

const PRIVATE_KEY = "server_key_private";
const PUBLIC_KEY = "server_key_public";

/** The label of a signature over an HTTP answer, and over a live channel frame. A signature made for one is never valid for the other. */
export const ANSWER_LABEL = "ruthless-v1";
export const LIVE_LABEL = "ruthless-v1-live";

/** What a Guard may choose as a nonce: 16 to 64 characters of base64url. */
export const NONCE = /^[A-Za-z0-9_-]{16,64}$/;

const parsed = new Map<string, KeyObject>();
const privateKeyOf = (b64: string): KeyObject => {
  let key = parsed.get(b64);
  if (!key) parsed.set(b64, (key = createPrivateKey({ key: Buffer.from(b64, "base64"), format: "der", type: "pkcs8" })));
  return key;
};

/** Makes the key pair when there is none. Called at every start, so the first Guard never waits for it. Returns the public key. */
export function ensureServerKey(db: Db): string {
  const existing = getSetting(db, PUBLIC_KEY);
  if (existing && getSetting(db, PRIVATE_KEY)) return existing;
  const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const pub = publicKey.export({ type: "spki", format: "der" }).toString("base64");
  setSetting(db, PRIVATE_KEY, privateKey.export({ type: "pkcs8", format: "der" }).toString("base64"));
  setSetting(db, PUBLIC_KEY, pub);
  return pub;
}

/** The public key as Guards, Docks and QR codes carry it: base64 of the DER SubjectPublicKeyInfo. */
export const serverPublicKey = (db: Db): string => ensureServerKey(db);

/** The bytes that get signed: the label and the lines, joined by line feeds. */
const message = (label: string, lines: string[]) => Buffer.from([label, ...lines].join("\n"), "utf8");

/** Signs `label` and `lines` with the Server's key. Returns base64 of the DER signature. */
export function signLines(db: Db, label: string, lines: string[]): string {
  ensureServerKey(db);
  return sign("sha256", message(label, lines), privateKeyOf(getSetting(db, PRIVATE_KEY)!)).toString("base64");
}

/** Checks a signature made by [signLines] (what the Guard does, and the tests do, with the pinned key). */
export function verifyLines(publicKey: string, label: string, lines: string[], signature: string): boolean {
  try {
    const key = createPublicKey({ key: Buffer.from(publicKey, "base64"), format: "der", type: "spki" });
    return verify("sha256", message(label, lines), key, Buffer.from(signature, "base64"));
  } catch {
    return false;
  }
}
