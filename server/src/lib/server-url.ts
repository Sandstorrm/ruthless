/** Settings key for the first address Guards reach the Server at (the Dock and the pairing QR code's `server`). Kept in step with the first of [SERVER_URLS_KEY]. */
export const SERVER_URL_KEY = "server_url";
/** Settings key for all the addresses, as a JSON array in the order a Guard tries them. */
export const SERVER_URLS_KEY = "server_urls";
/** How many addresses the list may hold. */
export const MAX_SERVER_URLS = 6;

/** Where the Server hosts the Guard APK. It needs no login, because an unpaired tablet has no token yet. */
export const GUARD_APK_PATH = "/v1/guard.apk";

/** Cleans up a Server URL typed by hand: http or https only, no login, query or trailing slash. Returns null when it is not usable. */
export function parseServerUrl(input: string): string | null {
  let url: URL;
  try {
    url = new URL(input.trim());
  } catch {
    return null;
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") return null;
  if (!url.hostname || url.username || url.password || url.search || url.hash) return null;
  return url.origin + url.pathname.replace(/\/+$/, "");
}

/** Cleans up a list of addresses: each one as [parseServerUrl] does, repeats dropped, order kept. Null when any is unusable or there are too many. */
export function parseServerUrls(input: unknown): string[] | null {
  if (!Array.isArray(input) || input.length > MAX_SERVER_URLS) return null;
  const out: string[] = [];
  for (const raw of input) {
    const url = typeof raw === "string" ? parseServerUrl(raw) : null;
    if (!url) return null;
    if (!out.includes(url)) out.push(url);
  }
  return out;
}

/** Devices can't reach the Server through an address that only means "this machine". */
export function isLoopback(serverUrl: string): boolean {
  const host = new URL(serverUrl).hostname;
  return host === "localhost" || host.endsWith(".localhost") || host === "[::1]" || /^127\./.test(host);
}

/** The text in the pairing QR code, which the Guard's scanner reads. `servers` (all the addresses) and `key` (the Server's public key) are left out when not given. */
export function pairingPayload(serverUrl: string, pairingToken: string, more: { servers?: string[]; key?: string } = {}): string {
  return JSON.stringify({
    ruthless: "pair", server: serverUrl,
    ...(more.servers && more.servers.length > 1 && { servers: more.servers }),
    ...(more.key && { key: more.key }),
    token: pairingToken,
  });
}

export function guardApkUrl(serverUrl: string): string {
  return serverUrl + GUARD_APK_PATH;
}
