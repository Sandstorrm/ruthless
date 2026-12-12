// The QR code for Android's setup wizard (tap the welcome screen six times on a factory reset tablet, then scan). It is
// plain Android Device Owner provisioning, with no Google service involved: the wizard joins Wi-Fi, downloads the Guard
// from the Server, checks it against the signing checksum, makes it Device Owner, and hands it the extras bundle, which
// is how the Guard pairs itself (`PolicyComplianceActivity`).
import type { Db } from "@/db";
import { apkPath } from "./dock-files";
import { apkSignatureChecksum } from "./apk-signature";
import { serverPublicKey } from "./server-key";
import { getServerUrls } from "./server-addresses";
import { guardApkUrl, isLoopback, SERVER_URL_KEY } from "./server-url";
import { getSetting } from "./settings";
import { getWifi, type WifiSettings } from "./setup-wifi";

export const GUARD_PACKAGE = "me.sandstorm.ruthless.guard";
export const GUARD_ADMIN_COMPONENT = `${GUARD_PACKAGE}/${GUARD_PACKAGE}.GuardAdminReceiver`;

const P = "android.app.extra.PROVISIONING_";

/** The JSON the wizard reads. The extras bundle carries what the Guard needs to pair, in the shape of the pairing QR code. */
export function setupPayload(o: { serverUrl: string; serverUrls?: string[]; serverKey?: string; checksum: string; pairingToken: string; wifi: WifiSettings | null }): string {
  const payload: Record<string, unknown> = {
    [`${P}DEVICE_ADMIN_COMPONENT_NAME`]: GUARD_ADMIN_COMPONENT,
    [`${P}DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION`]: guardApkUrl(o.serverUrl),
    [`${P}DEVICE_ADMIN_SIGNATURE_CHECKSUM`]: o.checksum,
    [`${P}SKIP_ENCRYPTION`]: true, // The tablet is already encrypted; this only skips the wait.
    [`${P}LEAVE_ALL_SYSTEM_APPS_ENABLED`]: true, // The Guard hides or suspends apps itself, by policy.
    [`${P}ADMIN_EXTRAS_BUNDLE`]: {
      ruthless: "pair", server: o.serverUrl, token: o.pairingToken,
      // An extras bundle holds strings, so the addresses are one string with a space between them (URLs have none).
      ...(o.serverUrls && o.serverUrls.length > 1 && { servers: o.serverUrls.join(" ") }),
      ...(o.serverKey && { key: o.serverKey }),
    },
  };
  if (o.wifi) {
    payload[`${P}WIFI_SSID`] = o.wifi.ssid;
    payload[`${P}WIFI_SECURITY_TYPE`] = o.wifi.security;
    if (o.wifi.password) payload[`${P}WIFI_PASSWORD`] = o.wifi.password;
    if (o.wifi.hidden) payload[`${P}WIFI_HIDDEN`] = true;
  }
  return JSON.stringify(payload);
}

export type SetupQrError = "server_url_required" | "server_url_loopback" | "apk_missing";

/** Builds the setup code's text for a pairing token the panel just made, or says what is missing. */
export async function buildSetupQr(db: Db, pairingToken: string): Promise<{ payload: string; wifi: boolean } | { error: SetupQrError }> {
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl) return { error: "server_url_required" };
  if (isLoopback(serverUrl)) return { error: "server_url_loopback" };
  const checksum = await apkSignatureChecksum(apkPath()).catch(() => null);
  if (!checksum) return { error: "apk_missing" };
  const wifi = getWifi(db);
  return { payload: setupPayload({ serverUrl, serverUrls: getServerUrls(db), serverKey: serverPublicKey(db), checksum, pairingToken, wifi }), wifi: wifi !== null };
}
