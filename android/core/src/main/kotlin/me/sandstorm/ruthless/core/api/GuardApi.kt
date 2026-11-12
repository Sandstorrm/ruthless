package me.sandstorm.ruthless.core.api

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.sandstorm.ruthless.core.model.AppInventory
import me.sandstorm.ruthless.core.model.Capabilities
import me.sandstorm.ruthless.core.model.CommandAck
import me.sandstorm.ruthless.core.model.CommandAcks
import me.sandstorm.ruthless.core.model.Heartbeat
import me.sandstorm.ruthless.core.model.LogEntry
import me.sandstorm.ruthless.core.model.LogUpload
import me.sandstorm.ruthless.core.model.LogUploadResult
import me.sandstorm.ruthless.core.model.PairRequest
import me.sandstorm.ruthless.core.model.PairResponse
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.model.TimersReply
import me.sandstorm.ruthless.core.model.TimersReport

/** The server answered with a status the call did not expect. 401 means the token is missing or invalid. */
class ApiException(val status: Int) : IOException("Server answered HTTP $status")

sealed interface PolicyPull {
    data class Updated(val bundle: PolicyBundle, val raw: String) : PolicyPull
    data object NotModified : PolicyPull
}

val GuardJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * Blocking client for the Guard protocol (schema/openapi.yaml). Call it off the main thread.
 * Network failures surface as [IOException]; unexpected statuses as [ApiException].
 */
class GuardApi(baseUrl: String, private val deviceToken: String? = null) {
    private val base = baseUrl.trim().trimEnd('/')

    /** The server's clock (epoch ms, whole seconds) from the `Date` header of the latest answer. 0 until there is one. */
    @Volatile var serverTimeMs: Long = 0
        private set

    fun pair(pairingToken: String): PairResponse {
        val (_, body) = request("POST", "/v1/pair", GuardJson.encodeToString(PairRequest(pairingToken)), authed = false, ok = setOf(200))
        return GuardJson.decodeFromString(body)
    }

    fun reportCapabilities(capabilities: Capabilities) {
        request("PUT", "/v1/device/capabilities", GuardJson.encodeToString(capabilities), authed = true, ok = setOf(204))
    }

    fun reportApps(inventory: AppInventory) {
        request("PUT", "/v1/device/apps", GuardJson.encodeToString(inventory), authed = true, ok = setOf(204))
    }

    /** Says the device is alive. Not a log entry: the server keeps the latest battery reading and the time. */
    fun sendHeartbeat(heartbeat: Heartbeat) {
        request("POST", "/v1/device/heartbeat", GuardJson.encodeToString(heartbeat), authed = true, ok = setOf(204))
    }

    /** Sends today's usage and the running grants. The answer says what the User's other devices used on the same day. */
    fun reportTimers(report: TimersReport): TimersReply {
        val (_, body) = request("PUT", "/v1/device/timers", GuardJson.encodeToString(report), authed = true, ok = setOf(200))
        return GuardJson.decodeFromString(body)
    }

    /** Pass the `bundleVersion` the device holds to get [PolicyPull.NotModified] when nothing changed. */
    fun pullPolicy(ifVersion: Long?): PolicyPull {
        val path = if (ifVersion == null) "/v1/policy" else "/v1/policy?ifVersion=$ifVersion"
        val (status, body) = request("GET", path, null, authed = true, ok = setOf(200, 304))
        if (status == 304) return PolicyPull.NotModified
        return PolicyPull.Updated(GuardJson.decodeFromString(body), body)
    }

    /** Tells the server this Guard is being removed. The device then stops showing under its User and the token stops working. */
    fun unregister() {
        request("POST", "/v1/device/unregister", null, authed = true, ok = setOf(204))
    }

    /** Sends acks that could not go over the live channel. The server ignores ones it already has, so a retry is safe. */
    fun ackCommands(acks: List<CommandAck>) {
        request("POST", "/v1/commands/ack", GuardJson.encodeToString(CommandAcks(acks)), authed = true, ok = setOf(204))
    }

    /** Uploads up to 500 entries, oldest first. The result says how far the server now holds the chain. */
    fun uploadLogs(entries: List<LogEntry>): LogUploadResult {
        val (_, body) = request("POST", "/v1/logs", GuardJson.encodeToString(LogUpload(entries)), authed = true, ok = setOf(200))
        return GuardJson.decodeFromString(body)
    }

    private fun request(method: String, path: String, body: String?, authed: Boolean, ok: Set<Int>): Pair<Int, String> {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            if (authed) conn.setRequestProperty("Authorization", "Bearer ${deviceToken ?: throw ApiException(401)}")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = conn.responseCode
            conn.date.takeIf { it > 0 }?.let { serverTimeMs = it }
            if (status !in ok) throw ApiException(status)
            val text = if (status == 200) conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } else ""
            return status to text
        } finally {
            conn.disconnect()
        }
    }
}
