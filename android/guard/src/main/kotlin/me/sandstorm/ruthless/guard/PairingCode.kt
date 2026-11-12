package me.sandstorm.ruthless.guard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What the Admin panel's pairing QR code carries: the Server URL and a one-time pairing token. */
data class PairingCode(val server: String, val token: String)

/** Reads the text of a scanned QR code. Returns null when it is not a Ruthless pairing code. */
fun parsePairingCode(text: String): PairingCode? {
    val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
    fun field(name: String) = runCatching { obj[name]?.jsonPrimitive?.contentOrNull }.getOrNull()?.trim()
    if (field("ruthless") != "pair") return null
    val server = field("server")?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return null
    val token = field("token")?.takeIf { it.isNotEmpty() } ?: return null
    return PairingCode(server, token)
}
