package me.sandstorm.ruthless.admin.pairing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the Server hosts the Guard APK; it needs no login (`GUARD_APK_PATH` in `server/src/lib/server-url.ts`). */
const val GUARD_APK_PATH = "/v1/guard.apk"

/**
 * The text in the pairing QR code, which the Guard's scanner reads (`pairingPayload` in `server-url.ts`). [serverUrl] is the first
 * address. `servers` (all of them, in order) is only there when there are several, and `key` (the Server's public key) when known.
 */
fun pairingPayload(serverUrl: String, pairingToken: String, servers: List<String> = emptyList(), key: String? = null): String =
    buildJsonObject {
        put("ruthless", "pair")
        put("server", serverUrl)
        if (servers.size > 1) put("servers", JsonArray(servers.map { JsonPrimitive(it) }))
        if (!key.isNullOrBlank()) put("key", key)
        put("token", pairingToken)
    }.toString()

/** The link in the Guard app QR code. */
fun guardApkUrl(serverUrl: String): String = serverUrl + GUARD_APK_PATH

/** Devices can't reach the Server through an address that only means "this machine" (`isLoopback` in `server-url.ts`). */
fun isLoopback(serverUrl: String): Boolean {
    val host = runCatching { java.net.URI(serverUrl).host }.getOrNull()?.lowercase() ?: return false
    return host == "localhost" || host.endsWith(".localhost") || host == "[::1]" || host == "::1" || Regex("^127\\.").containsMatchIn(host)
}
