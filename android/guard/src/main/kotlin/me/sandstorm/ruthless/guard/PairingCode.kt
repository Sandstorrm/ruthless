package me.sandstorm.ruthless.guard

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * What the Admin panel's pairing QR code carries: the Server URL (the primary address), a one-time pairing token, and
 * optionally the Server's other [servers] (its whole list, in the order to try them) and its public [key] to pin
 * (schema/IDENTITY.md). Only `server` and `token` are required.
 */
data class PairingCode(val server: String, val token: String, val servers: List<String> = emptyList(), val key: String? = null)

private fun isAddress(s: String) = s.startsWith("http://") || s.startsWith("https://")

/** Addresses from a space separated string, as the setup wizard's extras and the ADB broadcast carry them. Anything that is not http or https is dropped. */
fun parseServerList(text: String?): List<String> = text.orEmpty().split(' ', '\n', '\t').map { it.trim() }.filter { it.isNotEmpty() && isAddress(it) }

/** Reads the text of a scanned QR code. Returns null when it is not a Ruthless pairing code. */
fun parsePairingCode(text: String): PairingCode? {
    val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
    fun field(name: String) = runCatching { obj[name]?.jsonPrimitive?.contentOrNull }.getOrNull()?.trim()
    if (field("ruthless") != "pair") return null
    val server = field("server")?.takeIf { isAddress(it) } ?: return null
    val token = field("token")?.takeIf { it.isNotEmpty() } ?: return null
    val servers = (obj["servers"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }.filter(::isAddress)
    return PairingCode(server, token, servers, field("key")?.takeIf { it.isNotEmpty() })
}

/**
 * The pairing code inside the setup wizard's admin extras bundle (see `setup-qr.ts` on the Server). It has the same
 * fields as the pairing QR code, so it is read by the same rules, except that `servers` is a string of addresses separated by
 * spaces (the bundle holds strings only). Returns null when the bundle is not one of ours.
 */
fun pairingFromExtras(get: (String) -> String?): PairingCode? {
    if (get("ruthless")?.trim() != "pair") return null
    val server = get("server")?.trim()?.takeIf { isAddress(it) } ?: return null
    val token = get("token")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return PairingCode(server, token, parseServerList(get("servers")), get("key")?.trim()?.takeIf { it.isNotEmpty() })
}
