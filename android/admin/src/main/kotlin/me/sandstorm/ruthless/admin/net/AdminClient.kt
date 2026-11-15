package me.sandstorm.ruthless.admin.net

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The Admin API's JSON. Unknown fields are ignored so a newer Server does not break an older app. */
val AdminJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

/** The Server answered with an error status. [error] is the `error` code from its JSON body when there is one. */
class AdminApiException(val status: Int, val error: String?, val body: String) : IOException("HTTP $status${error?.let { ": $it" } ?: ""}")

sealed interface LoginResult {
    data class Ok(val token: String) : LoginResult
    data object WrongPassword : LoginResult
    data class Locked(val retryAfterMs: Long) : LoginResult
    data object NeedsSetup : LoginResult
    data class Failed(val message: String) : LoginResult
}

/**
 * Client for the panel's admin API (`/api/admin/...`), with the admin token as a Bearer header. Every call is a suspend
 * function that runs on the IO dispatcher. A 401 signs the app out. Failures are [IOException]s: [AdminApiException] for
 * an error status, the plain network exception when the Server cannot be reached.
 */
class AdminClient(private val session: Session) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    /**
     * Sends a request and returns the JSON answer (`JsonNull` when there is no body). [path] starts with `/`;
     * [query] entries with a null value are left out.
     */
    suspend fun request(method: String, path: String, body: JsonElement? = null, query: Map<String, String?> = emptyMap()): JsonElement =
        withContext(Dispatchers.IO) {
            val base = session.serverUrl
            if (base.isEmpty()) throw IOException("No Server URL")
            val url = (base + path).toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) } }.build()
            val rb = when {
                body != null -> AdminJson.encodeToString(JsonElement.serializer(), body).toRequestBody(JSON)
                method == "GET" || method == "HEAD" -> null
                else -> "".toRequestBody(JSON)
            }
            val req = Request.Builder().url(url).method(method, rb).apply { session.token?.let { header("Authorization", "Bearer $it") } }.build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (res.code == 401) session.signOut()
                if (!res.isSuccessful) throw AdminApiException(res.code, errorCode(text), text)
                if (text.isBlank()) JsonNull else AdminJson.parseToJsonElement(text)
            }
        }

    suspend fun get(path: String, query: Map<String, String?> = emptyMap()) = request("GET", path, null, query)
    suspend fun post(path: String, body: JsonElement? = null) = request("POST", path, body)
    suspend fun put(path: String, body: JsonElement? = null) = request("PUT", path, body)
    suspend fun patch(path: String, body: JsonElement? = null) = request("PATCH", path, body)
    suspend fun delete(path: String) = request("DELETE", path)

    /** Decodes the answer to [T]. */
    suspend inline fun <reified T> getAs(path: String, query: Map<String, String?> = emptyMap()): T =
        AdminJson.decodeFromJsonElement(kotlinx.serialization.serializer<T>(), get(path, query))

    /** Signs in with the admin password. Does not touch the [Session]; the caller stores the token. */
    suspend fun login(serverUrl: String, password: String): LoginResult = withContext(Dispatchers.IO) {
        try {
            val status = http.newCall(Request.Builder().url("$serverUrl/api/admin/status").build()).execute().use { it.body?.string().orEmpty() }
            if (AdminJson.parseToJsonElement(status).jsonObject["setupComplete"]?.jsonPrimitive?.content == "false") return@withContext LoginResult.NeedsSetup
            val body = AdminJson.encodeToString(JsonElement.serializer(), JsonObject(mapOf("password" to kotlinx.serialization.json.JsonPrimitive(password))))
            val req = Request.Builder().url("$serverUrl/api/admin/login").post(body.toRequestBody(JSON)).build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                when {
                    res.isSuccessful -> LoginResult.Ok(AdminJson.parseToJsonElement(text).jsonObject["token"]!!.jsonPrimitive.content)
                    res.code == 429 -> LoginResult.Locked(AdminJson.parseToJsonElement(text).jsonObject["retryAfterMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0)
                    res.code == 401 -> LoginResult.WrongPassword
                    else -> LoginResult.Failed("The Server answered HTTP ${res.code}")
                }
            }
        } catch (e: IOException) {
            LoginResult.Failed(e.message ?: "Could not reach the Server")
        } catch (e: IllegalArgumentException) {
            LoginResult.Failed("That is not a valid Server address")
        }
    }

    private fun errorCode(text: String): String? = try {
        (AdminJson.parseToJsonElement(text) as? JsonObject)?.get("error")?.jsonPrimitive?.content
    } catch (_: Exception) {
        null
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
