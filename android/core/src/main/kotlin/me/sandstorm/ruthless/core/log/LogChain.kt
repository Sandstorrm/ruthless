package me.sandstorm.ruthless.core.log

import java.security.MessageDigest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.sandstorm.ruthless.core.model.LogEntry

/** `prevHash` of the first entry in a chain. */
val GENESIS_HASH: String = "0".repeat(64)

private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
private val INTEGER = Regex("-?(0|[1-9][0-9]*)")

/**
 * RFC 8785 (JCS) serialisation, restricted to what schema/LOGS.md allows: numbers are integers below 2^53 in size.
 * Anything else throws, so a bad value fails at the call site instead of producing a hash the server can't match.
 * Mirrors `canonicalJson` in server/src/lib/log-chain.ts.
 */
fun canonicalJson(value: JsonElement): String = StringBuilder().also { write(value, it) }.toString()

private fun write(value: JsonElement, out: StringBuilder) {
    when (value) {
        is JsonNull -> out.append("null")
        is JsonPrimitive -> when {
            value.isString -> writeString(value.content, out)
            value.content == "true" || value.content == "false" -> out.append(value.content)
            else -> {
                require(INTEGER.matches(value.content)) { "Log data allows integers only, got ${value.content}" }
                val n = value.content.toLongOrNull()
                require(n != null && n in -MAX_SAFE_INTEGER..MAX_SAFE_INTEGER) { "Log data integer out of range: ${value.content}" }
                out.append(n.toString())
            }
        }
        is JsonArray -> {
            out.append('[')
            value.forEachIndexed { i, e -> if (i > 0) out.append(','); write(e, out) }
            out.append(']')
        }
        is JsonObject -> {
            out.append('{')
            // String comparison is by UTF-16 code unit, which is the order JCS asks for.
            value.keys.sorted().forEachIndexed { i, k ->
                if (i > 0) out.append(',')
                writeString(k, out)
                out.append(':')
                write(value.getValue(k), out)
            }
            out.append('}')
        }
    }
}

/** Escapes the way JSON.stringify does: `"`, `\`, the named control escapes, and other controls as lowercase \u00xx. */
private fun writeString(s: String, out: StringBuilder) {
    out.append('"')
    for (c in s) {
        when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\b' -> out.append("\\b")
            c == '\u000C' -> out.append("\\f")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> out.append(c)
        }
    }
    out.append('"')
}

/** The hash of an entry (schema/LOGS.md). */
fun entryHash(seq: Long, ts: Long, bootElapsedMs: Long?, type: String, data: JsonObject, prevHash: String): String {
    val text = "$seq|$ts|${bootElapsedMs ?: 0}|$type|${canonicalJson(data)}|$prevHash"
    return MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

fun LogEntry.computeHash(): String = entryHash(seq, ts, bootElapsedMs, type, data, prevHash)

/** Builds the entry that follows [prevHash] (use [GENESIS_HASH] for the first). */
fun buildEntry(seq: Long, ts: Long, bootElapsedMs: Long?, type: String, data: JsonObject, prevHash: String): LogEntry =
    LogEntry(seq = seq, ts = ts, type = type, data = data, prevHash = prevHash, hash = entryHash(seq, ts, bootElapsedMs, type, data, prevHash), bootElapsedMs = bootElapsedMs)
