package me.sandstorm.ruthless.core.api

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.sandstorm.ruthless.core.model.AppInventory
import me.sandstorm.ruthless.core.model.Capabilities
import me.sandstorm.ruthless.core.model.CommandAck
import me.sandstorm.ruthless.core.model.CommandAcks
import me.sandstorm.ruthless.core.model.HelloResponse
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

/** How long a passed hello check counts for an address on the same network (schema/IDENTITY.md, "What a Guard does" 2). */
const val HELLO_VALID_MS = 2 * 60 * 1000L

/**
 * What a Guard knows about who it is talking to, shared by every [GuardApi] it makes so the hello check is not repeated
 * for each call. With a [key] the Guard is **pinned**: every answer must be signed by it. Without one it is unpinned: it
 * learns the key an address reports at `/v1/hello`, and [learned] holds it once an authenticated call has succeeded under it,
 * for the caller to store and pass to [pin] (trust on first use). [networkId] names the active network (null for none), so a
 * change of network ends every check at once; [now] is a monotonic clock in ms. Both are injectable so this runs in unit tests.
 */
class ServerTrust(
    key: String? = null,
    private val networkId: () -> Long? = { null },
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** The pinned key, or null while unpinned. */
    @Volatile var key: String? = key
        private set

    /** The key an unpinned Guard learned from the first successful authenticated call. Null once pinned, or until that call. */
    @Volatile var learned: String? = null
        private set

    /** Called once, when [learned] is set. Runs on the thread of the call that succeeded. */
    @Volatile var onLearned: ((String) -> Unit)? = null

    private class Check(val network: Long?, val at: Long)
    private val checks = ConcurrentHashMap<String, Check>()
    private val candidates = ConcurrentHashMap<String, String>() // The key each address reported at /v1/hello while unpinned.

    /** Pins [newKey], or goes back to unpinned with null. A key that is the one just learned keeps the checks already made. */
    fun pin(newKey: String?) {
        if (newKey == key) return
        val keep = newKey != null && newKey == learned
        key = newKey
        learned = null
        if (!keep) {
            checks.clear()
            candidates.clear()
        }
    }

    /** The key an answer from [address] must be signed by, or null when there is none to check against (an older Server). */
    internal fun keyFor(address: String): String? = key ?: candidates[address]

    internal fun isFresh(address: String): Boolean {
        val c = checks[address] ?: return false
        return c.network == networkId() && now() - c.at in 0 until HELLO_VALID_MS
    }

    internal fun passed(address: String, reported: String?) {
        if (reported != null) candidates[address] = reported else candidates.remove(address)
        checks[address] = Check(networkId(), now())
    }

    internal fun failed(address: String) {
        checks.remove(address)
        candidates.remove(address)
    }

    /** An authenticated call to [address] succeeded and its answer verified: an unpinned Guard now has a key to keep. */
    internal fun succeeded(address: String) {
        if (key != null) return
        val c = candidates[address] ?: return
        val first = synchronized(this) { if (learned == null) { learned = c; true } else false }
        if (first) onLearned?.invoke(c)
    }

    /** What an unpinned Guard has already learned, which another address must agree with. */
    internal fun conflicts(reported: String): Boolean = learned?.let { it != reported } ?: false
}

/**
 * Blocking client for the Guard protocol (schema/openapi.yaml) at one address. Call it off the main thread.
 * Network failures surface as [IOException]; unexpected statuses as [ApiException].
 *
 * Identity (schema/IDENTITY.md): every request carries a fresh `X-Ruthless-Nonce`. Before a request sends a secret (the device
 * token, or the pairing token) the client calls `GET /v1/hello` and checks the signature, once per address and network for
 * [HELLO_VALID_MS]; an address that fails the check gets nothing and the call fails with an [IOException]. When [trust] holds a
 * key, every answer must carry a signature that verifies, whatever its status; one that does not is an [IOException] too.
 */
class GuardApi(
    baseUrl: String,
    private val deviceToken: String? = null,
    private val trust: ServerTrust = ServerTrust(),
    private val connectTimeoutMs: Int = 8_000,
) {
    private val base = baseUrl.trim().trimEnd('/')

    /** The server's clock (epoch ms, whole seconds) from the `Date` header of the latest answer. 0 until there is one. */
    @Volatile var serverTimeMs: Long = 0
        private set

    /** Pairs with the Server. The pairing token is a secret, so the hello check comes first. */
    fun pair(pairingToken: String): PairResponse {
        val (_, body) = request("POST", "/v1/pair", GuardJson.encodeToString(PairRequest(pairingToken)), authed = false, secret = true, ok = setOf(200))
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

    /** Sends the JPEG a `screenshot` command asked for. The server holds it for the panel and does not store it. */
    fun uploadScreenshot(commandId: String, jpeg: ByteArray) {
        val path = "/v1/device/screenshot?commandId=" + java.net.URLEncoder.encode(commandId, "UTF-8")
        request("POST", path, jpeg, "image/jpeg", authed = true, ok = setOf(200), readTimeoutMs = 20_000)
    }

    /**
     * Downloads the Guard APK the server hosts (`GET /v1/guard.apk`, public) into [dest] and returns its size and SHA-256
     * in hex, for the caller to check against what `update_guard` promised. The file is left in place either way.
     * No identity check: the file is checked against its size and checksum, and Android against the signing certificate.
     */
    fun downloadGuardApk(dest: File): Pair<Long, String> {
        val conn = URL("$base/v1/guard.apk").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = 30_000
            if (conn.responseCode != 200) throw ApiException(conn.responseCode)
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                        size += n
                    }
                }
            }
            return size to digest.digest().joinToString("") { "%02x".format(it) }
        } finally {
            conn.disconnect()
        }
    }

    /** The key an answer from this address must be signed by (the pinned one, or what hello reported while unpinned). */
    val expectedKey: String? get() = trust.keyFor(base)

    /**
     * The hello check: asks `GET /v1/hello` with a fresh nonce and checks the answer. Pinned, the signature must verify under
     * the pinned key. Unpinned, it must verify under the key the answer reports (which is then what this address's answers are
     * held to); a Server without `/v1/hello` (404) is let through unchecked, as before. Throws [IOException] when the address
     * fails, and the caller must send nothing secret to it. Free when the same address passed on the same network within
     * [HELLO_VALID_MS].
     */
    fun verifyServer() {
        if (trust.isFresh(base)) return
        try {
            hello()
        } catch (e: IOException) {
            trust.failed(base)
            throw e
        }
    }

    private fun hello() {
        val nonce = ServerIdentity.newNonce()
        val conn = URL("$base/v1/hello").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = 10_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty(ServerIdentity.NONCE_HEADER, nonce)
            val status = conn.responseCode
            val body = readBody(conn, status)
            val signature = conn.getHeaderField(ServerIdentity.SIGNATURE_HEADER)
            val pinned = trust.key
            if (pinned != null) {
                if (status != 200) throw ServerIdentityException("The Server at $base answered the identity check with HTTP $status")
                if (!ServerIdentity.verifyAnswer(pinned, signature, nonce, status, body)) throw ServerIdentityException("The Server at $base did not prove its identity")
                trust.passed(base, null)
                return
            }
            if (status == 404) { // A Server from before identity existed: nothing to check against.
                trust.passed(base, null)
                return
            }
            if (status != 200) throw ServerIdentityException("The Server at $base answered the identity check with HTTP $status")
            val reported = try {
                GuardJson.decodeFromString<HelloResponse>(body.toString(Charsets.UTF_8)).serverKey
            } catch (e: IllegalArgumentException) {
                throw ServerIdentityException("The Server at $base sent an unreadable identity answer")
            }
            if (!ServerIdentity.verifyAnswer(reported, signature, nonce, status, body)) throw ServerIdentityException("The Server at $base did not prove its identity")
            if (trust.conflicts(reported)) throw ServerIdentityException("The Server at $base has a different identity than the one this Guard learned")
            trust.passed(base, reported)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection, status: Int): ByteArray {
        if (status == 204 || status == 304) return ByteArray(0)
        val stream = (if (status >= 400) conn.errorStream else conn.inputStream) ?: return ByteArray(0)
        return stream.use { it.readBytes() }
    }

    private fun request(
        method: String, path: String, body: String?, authed: Boolean, ok: Set<Int>, secret: Boolean = authed,
    ): Pair<Int, String> = request(method, path, body?.toByteArray(Charsets.UTF_8), "application/json", authed, ok, secret = secret)

    private fun request(
        method: String, path: String, body: ByteArray?, contentType: String, authed: Boolean, ok: Set<Int>,
        secret: Boolean = authed, readTimeoutMs: Int = 15_000,
    ): Pair<Int, String> {
        val token = if (authed) deviceToken ?: throw ApiException(401) else null
        if (secret) verifyServer() // Nothing secret goes to an address that has not proved itself.
        val nonce = ServerIdentity.newNonce()
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty(ServerIdentity.NONCE_HEADER, nonce)
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", contentType)
                conn.outputStream.use { it.write(body) }
            }
            val status = conn.responseCode
            val answer = readBody(conn, status)
            val key = trust.keyFor(base)
            if (key != null && !ServerIdentity.verifyAnswer(key, conn.getHeaderField(ServerIdentity.SIGNATURE_HEADER), nonce, status, answer)) {
                trust.failed(base)
                throw ServerIdentityException("The answer from $base was not signed by the Server")
            }
            conn.date.takeIf { it > 0 }?.let { serverTimeMs = it }
            if (status !in ok) throw ApiException(status)
            if (secret) trust.succeeded(base)
            return status to answer.toString(Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }
}
