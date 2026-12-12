import { getDb } from "@/db";
import { json } from "@/lib/http";
import { serverPublicKey } from "@/lib/server-key";
import { signed } from "@/lib/signed";

export const dynamic = "force-dynamic";

/** Public. The answer is signed when the request carries a nonce, which is how a Guard checks it is talking to this Server (schema/IDENTITY.md). */
export const GET = signed(() => json({ serverKey: serverPublicKey(getDb()), version: Number(process.env.RUTHLESS_VERSION) || 0 }));
