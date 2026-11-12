/** Settings key for the address Guards reach the Server at. The pairing QR code carries it. */
export const SERVER_URL_KEY = "server_url";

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

/** Devices can't reach the Server through an address that only means "this machine". */
export function isLoopback(serverUrl: string): boolean {
  const host = new URL(serverUrl).hostname;
  return host === "localhost" || host.endsWith(".localhost") || host === "[::1]" || /^127\./.test(host);
}

/** The text in the pairing QR code, which the Guard's scanner reads. */
export function pairingPayload(serverUrl: string, pairingToken: string): string {
  return JSON.stringify({ ruthless: "pair", server: serverUrl, token: pairingToken });
}

export function guardApkUrl(serverUrl: string): string {
  return serverUrl + GUARD_APK_PATH;
}
