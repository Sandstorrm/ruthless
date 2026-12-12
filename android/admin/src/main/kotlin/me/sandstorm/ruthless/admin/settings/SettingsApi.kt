package me.sandstorm.ruthless.admin.settings

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.net.AdminClient

/** Everything the Settings page shows except the Docks, which refresh on their own. */
data class SettingsData(
    /** The Server's addresses in the order tablets try them; empty until one is saved. */
    val serverUrls: List<String>,
    val timeZone: String,
    val heartbeatMs: Long,
    val countGrants: Boolean,
    val playStoreWhileDocked: Boolean,
    val quick: QuickSignInDto,
    val wifi: WifiDto,
) {
    /** The primary address (the first), or null until one is saved. */
    val serverUrl: String? get() = serverUrls.firstOrNull()
}

/** Reads every settings route at once. */
suspend fun AdminClient.loadSettings(): SettingsData = coroutineScope {
    val url = async { getAs<ServerUrlDto>("/api/admin/settings/server-url") }
    val zone = async { getAs<TimeZoneDto>("/api/admin/settings/time-zone") }
    val heartbeat = async { getAs<HeartbeatDto>("/api/admin/settings/heartbeat") }
    val grants = async { getAs<GrantsDto>("/api/admin/settings/grants") }
    val playStore = async { getAs<PlayStoreDto>("/api/admin/settings/play-store") }
    val quick = async { getAs<QuickSignInDto>("/api/admin/settings/quick-sign-in") }
    val wifi = async { getAs<WifiDto>("/api/admin/settings/wifi") }
    SettingsData(url.await().addresses, zone.await().timeZone, heartbeat.await().intervalMs, grants.await().countTowardsLimits, playStore.await().whileDocked, quick.await(), wifi.await())
}

suspend fun AdminClient.loadDocks(): DocksDto = getAs<DocksDto>("/api/admin/docks")

/** The Server's `error` code of a failed call, when it sent one. */
val Throwable.apiError: String? get() = (this as? AdminApiException)?.error

/**
 * Runs [block] and returns null when it worked. When it fails, the result is [message] for the Server's error code, else
 * [fallback] for any other error status, else what went wrong on the way (no network). Only network and API failures are caught.
 */
suspend fun attempt(fallback: String, message: (String?) -> String? = { null }, block: suspend () -> Unit): String? = try {
    block()
    null
} catch (e: IOException) {
    message(e.apiError) ?: (if (e is AdminApiException) fallback else e.message?.takeIf { it.isNotBlank() } ?: "Could not reach the Server")
}

private fun body(vararg pairs: Pair<String, JsonElement>): JsonObject = buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } }

/** Saves the Server's address list, the first being the primary. An empty list clears it. */
suspend fun AdminClient.saveServerUrls(urls: List<String>) { put("/api/admin/settings/server-url", ServerUrlList.body(urls)) }
/** Asks the Server to call [url] and say whether it is this Server. A bad address is a 400 `invalid_server_url`. */
suspend fun AdminClient.checkServerUrl(url: String): ServerCheckDto =
    AdminJson.decodeFromJsonElement(ServerCheckDto.serializer(), post("/api/admin/settings/server-url/check", body("serverUrl" to JsonPrimitive(url))))
suspend fun AdminClient.saveTimeZone(zone: String) { put("/api/admin/settings/time-zone", body("timeZone" to JsonPrimitive(zone))) }
suspend fun AdminClient.saveHeartbeat(ms: Long) { put("/api/admin/settings/heartbeat", body("intervalMs" to JsonPrimitive(ms))) }
suspend fun AdminClient.saveGrants(count: Boolean) { put("/api/admin/settings/grants", body("countTowardsLimits" to JsonPrimitive(count))) }
suspend fun AdminClient.savePlayStore(whileDocked: Boolean) { put("/api/admin/settings/play-store", body("whileDocked" to JsonPrimitive(whileDocked))) }
suspend fun AdminClient.saveQuickEnabled(on: Boolean) { put("/api/admin/settings/quick-sign-in", body("enabled" to JsonPrimitive(on))) }
suspend fun AdminClient.saveQuick(patch: JsonObject) { put("/api/admin/settings/quick-sign-in", patch) }
suspend fun AdminClient.clearQuick() { delete("/api/admin/settings/quick-sign-in") }
suspend fun AdminClient.saveWifi(patch: JsonObject) { put("/api/admin/settings/wifi", patch) }
suspend fun AdminClient.clearWifi() { delete("/api/admin/settings/wifi") }

/**
 * Follows a Dock command until the Dock answers it, asking once per [everyMs] up to [tries] times. Null when it never answered
 * in time. A command that is still `pending` is not an answer.
 */
suspend fun AdminClient.awaitCommand(dockId: String, commandId: String, tries: Int, everyMs: Long = 1000): CommandDto? {
    repeat(tries) {
        delay(everyMs)
        val list = try {
            getAs<CommandsDto>("/api/admin/docks/$dockId/commands")
        } catch (_: IOException) {
            return@repeat
        }
        val c = list.commands.firstOrNull { it.id == commandId }
        if (c != null && c.status != "pending") return c
    }
    return null
}
