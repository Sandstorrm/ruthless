package me.sandstorm.ruthless.admin.pairing

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the Server hosts the Guard APK; it needs no login (`GUARD_APK_PATH` in `server/src/lib/server-url.ts`). */
const val GUARD_APK_PATH = "/v1/guard.apk"

/** The text in the pairing QR code, which the Guard's scanner reads (`pairingPayload` in `server-url.ts`). */
fun pairingPayload(serverUrl: String, pairingToken: String): String =
    buildJsonObject {
        put("ruthless", "pair")
        put("server", serverUrl)
        put("token", pairingToken)
    }.toString()

/** The link in the Guard app QR code. */
fun guardApkUrl(serverUrl: String): String = serverUrl + GUARD_APK_PATH

/** Devices can't reach the Server through an address that only means "this machine" (`isLoopback` in `server-url.ts`). */
fun isLoopback(serverUrl: String): Boolean {
    val host = runCatching { java.net.URI(serverUrl).host }.getOrNull()?.lowercase() ?: return false
    return host == "localhost" || host.endsWith(".localhost") || host == "[::1]" || host == "::1" || Regex("^127\\.").containsMatchIn(host)
}
