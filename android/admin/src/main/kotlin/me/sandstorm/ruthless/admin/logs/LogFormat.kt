package me.sandstorm.ruthless.admin.logs

import kotlin.math.abs
import kotlin.math.floor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Turns a log entry into words, like the panel's Logs page. This is a port of `server/src/lib/log-format.ts`: keep the two
// in step (`LogFormatTest` runs the cases of `log-format.test.ts`). The event types and their `data` are in schema/LOGS.md.
// A newer Guard may send types this does not know; those fall back to "key: value" pairs.

enum class EventTone { Info, Bad, Quiet }

data class Described(val label: String, val summary: String, val tone: EventTone)

private val LABELS: List<Pair<String, String>> = listOf(
    "heartbeat" to "Heartbeat",
    "boot" to "Boot",
    "policy_applied" to "Policy applied",
    "app_usage" to "App used",
    "screen_on" to "Screen on",
    "screen_off" to "Screen off",
    "charging_start" to "Charging",
    "charging_stop" to "Unplugged",
    "app_installed" to "App installed",
    "app_removed" to "App removed",
    "network_changed" to "Network",
    "app_blocked_attempt" to "Blocked app opened",
    "pin_attempt" to "PIN attempt",
    "installs_override" to "Installs allowed",
    "grant" to "Timed grant",
    "rule_blocked" to "Blocked by a rule",
    "volume_clamped" to "Volume lowered",
    "setup" to "Set up",
    "removal_started" to "Guard removal",
    "removal_requested" to "Removal requested",
    "device_forgotten" to "Device forgotten",
    "device_renamed" to "Renamed",
    "device_moved" to "Moved to another User",
    "live_connected" to "Server: connected",
    "live_disconnected" to "Server: disconnected",
    "live_refused" to "Live action refused",
    "live_opened" to "Live channel opened",
    "live_closed" to "Live channel closed",
    "live_failed" to "Live channel failed",
    "service_started" to "Guard service started",
    "doze_changed" to "Doze",
    "power_save_changed" to "Power saving",
    "guard_update_committed" to "Update handed to Android",
    "guard_update_status" to "Update status",
    "guard_update_session" to "Update session",
    "flags_dismissed" to "Flags dismissed",
    "docked" to "Docked",
    "docking_checked" to "Docking check",
    "dock_problem" to "Dock could not set",
    "timeout_started" to "Timeout started",
    "timeout_ended" to "Timeout ended",
    "penalty_given" to "Penalty",
    "penalty_cancelled" to "Penalty cancelled",
    "token_rotated" to "Token rotated",
    "guard_update" to "Guard update",
    "guard_updated" to "Guard updated",
    "guard_update_failed" to "Guard update failed",
    "command_ack" to "Command done",
    "tamper" to "Tamper",
)

private val LABEL_OF = LABELS.toMap()

/** Event types in the order the filter lists them. */
val EVENT_TYPES: List<String> = LABELS.map { it.first }

fun eventLabel(type: String): String =
    LABEL_OF[type] ?: type.replace('_', ' ').replaceFirstChar { it.uppercase() }

/** JavaScript's `Math.round`: halves go up. */
private fun round(x: Double): Long = floor(x + 0.5).toLong()

fun duration(ms: Double): String {
    val s = round(ms / 1000)
    if (s < 60) return "$s s"
    val m = round(s / 60.0)
    if (m < 60) return "$m min"
    val h = m / 60
    return if (m % 60 != 0L) "$h h ${m % 60} min" else "$h h"
}

fun duration(ms: Long): String = duration(ms.toDouble())

private val RULE_REASONS = mapOf("daily_limit" to "its daily limit", "schedule" to "its schedule", "restricted_day" to "a restricted day")

private val BLOCKED_WHY = RULE_REASONS + mapOf(
    "policy" to "the app lists",
    "play_store" to "the Play Store setting",
    "play_store_screen_on" to "the Play Store only shows while docked with the screen off",
)

private typealias Data = JsonObject

/** A JSON number as a Double, or null for anything else (JavaScript's `typeof v === "number"`). */
private fun num(v: JsonElement?): Double? = if (v is JsonPrimitive && !v.isString && v !is JsonNull) v.content.toDoubleOrNull() else null

private fun str(v: JsonElement?): String? = if (v is JsonPrimitive && v.isString) v.content else null

/** JavaScript truthiness. */
private fun truthy(v: JsonElement?): Boolean = when {
    v == null || v is JsonNull -> false
    v is JsonPrimitive && v.isString -> v.content.isNotEmpty()
    v is JsonPrimitive -> v.content.let { it == "true" || (it != "false" && (it.toDoubleOrNull()?.let { d -> d != 0.0 && !d.isNaN() } ?: true)) }
    else -> true
}

private fun truthy(s: String?): Boolean = !s.isNullOrEmpty()
private fun truthy(d: Double?): Boolean = d != null && d != 0.0 && !d.isNaN()

/** A number the way JavaScript prints it: `15`, not `15.0`. */
private fun n(d: Double): String = if (d == floor(d) && abs(d) < 1e15) d.toLong().toString() else d.toString()

/** `${value}` in JavaScript: a missing field reads "undefined". */
private fun js(v: JsonElement?): String = when {
    v == null -> "undefined"
    v is JsonNull -> "null"
    v is JsonPrimitive && !v.isString -> num(v)?.let(::n) ?: v.content
    v is JsonPrimitive -> v.content
    else -> v.toString()
}

private fun tamperText(kind: String, d: Data, app: (String) -> String): String? = when (kind) {
    "time_changed" -> "The clock was moved ${if (num(d["deltaMs"]).let { it != null && it < 0 }) "back" else "forward"} by ${duration(abs(num(d["deltaMs"]) ?: 0.0))}."
    "usb_debugging_changed" -> "USB debugging was turned ${if (truthy(d["enabled"])) "on" else "off"}."
    "user_count_changed" -> "Android users changed from ${js(d["previous"])} to ${js(d["count"])}."
    "boots_without_guard" -> "The device restarted ${js(d["missed"])} ${if (num(d["missed"]) == 1.0) "time" else "times"} without the Guard noticing (safe mode, or the Guard was stopped)."
    "guard_gap" -> "The Guard stopped logging for ${duration(num(d["gapMs"]) ?: 0.0)}."
    "blocked_app_foreground" -> "${app(str(d["package"]) ?: "An app")} came to the front although ${BLOCKED_WHY[str(d["reason"]) ?: ""] ?: "a rule"} blocks it."
    "admin_disabled" -> "The Guard's device admin was turned off."
    else -> null
}

private fun pairs(data: Data): String =
    data.entries.joinToString(" · ") { (k, v) -> "$k: ${if (v is JsonObject || v is JsonArray || v is JsonNull) v.toString() else js(v)}" }

/** [app] turns a package name into what to show for it (its name). */
fun describeEvent(type: String, data: JsonObject, app: (String) -> String): Described {
    val label = eventLabel(type)
    val pkg = str(data["package"])
    fun quiet(summary: String) = Described(label, summary, EventTone.Quiet)
    fun info(summary: String) = Described(label, summary, EventTone.Info)
    fun bad(summary: String) = Described(label, summary, EventTone.Bad)
    when (type) {
        "heartbeat" -> return quiet(
            listOfNotNull(
                if (num(data["batteryPercent"]) != null) "Battery ${js(data["batteryPercent"])}%${if (truthy(data["charging"])) ", charging" else ""}" else null,
                if (data["online"] == JsonPrimitive(false)) "offline" else null,
            ).joinToString(", "),
        )
        "boot" -> return quiet(if (num(data["bootCount"]) != null) "Boot number ${js(data["bootCount"])}" else "")
        "policy_applied" -> return info(if (num(data["bundleVersion"]) != null) "Policy version ${js(data["bundleVersion"])}" else "")
        "app_usage" -> if (truthy(pkg)) return info("${app(pkg!!)} for ${duration(num(data["durationMs"]) ?: 0.0)}")
        "screen_on", "screen_off" -> return info("")
        "charging_start" -> return info(
            "Plugged in${if (truthy(str(data["plugged"])) && str(data["plugged"]) != "none") " (${js(data["plugged"])})" else ""}" +
                (if (num(data["batteryPercent"]) != null) " at ${js(data["batteryPercent"])}%" else ""),
        )
        "charging_stop" -> return info(if (num(data["batteryPercent"]) != null) "At ${js(data["batteryPercent"])}%" else "")
        "app_installed" -> if (truthy(pkg)) return info("${app(pkg!!)} ${if (truthy(data["replaced"])) "was updated" else "was installed"}")
        "app_removed" -> if (truthy(pkg)) return info("${app(pkg!!)} was removed")
        "network_changed" -> return info(
            if (data["connected"] == JsonPrimitive(false)) {
                "Disconnected"
            } else {
                "Connected${if (truthy(str(data["transport"])) && str(data["transport"]) != "none") " over ${if (str(data["transport"]) == "wifi") "Wi-Fi" else js(data["transport"])}" else ""}"
            },
        )
        "pin_attempt" -> return info(
            if (truthy(data["success"])) "Correct PIN" else "Wrong PIN${if (truthy(num(data["lockedMs"]))) ", locked for ${duration(num(data["lockedMs"])!!)}" else ""}",
        )
        "setup" -> return info(
            (if (num(data["version"]) != null) "Guard version ${js(data["version"])} set up on this device" else "Guard set up on this device") +
                when (data["batteryExempt"]) {
                    JsonPrimitive(true) -> ", exempt from battery optimization"
                    JsonPrimitive(false) -> ", not exempt from battery optimization, so Android may stop it to save power"
                    else -> ""
                },
        )
        "removal_started" -> return bad("The Guard is being removed from this device. It unregistered itself from the User.")
        "removal_requested" -> return bad(
            if (truthy(data["online"])) {
                "Removal requested from the panel. The device was online and is removing its Guard."
            } else {
                "Removal requested from the panel. The device was offline: it has 24 hours to reconnect and remove its Guard."
            },
        )
        "device_forgotten" -> return bad(
            if (str(data["reason"]) == "admin") {
                "The admin stopped waiting for the device to remove itself, so the server forgot it."
            } else {
                "The device did not reconnect within 24 hours of the removal request, so the server forgot it."
            },
        )
        "device_renamed" -> return info("Renamed from ${str(data["from"]) ?: "its old name"} to ${str(data["to"]) ?: "a new name"}")
        "device_moved" -> return info("Moved from ${str(data["fromUser"]) ?: "another User"} to ${str(data["toUser"]) ?: "another User"}")
        "docked" -> return info(
            if (data["docked"] == JsonPrimitive(true)) "Counted as docked: installs are allowed and the Play Store shows while the screen is off" else "No longer counted as docked",
        )
        "docking_checked" -> {
            val result = str(data["result"])
            val stay = num(data["stayMinutes"])
            val whenText = if (truthy(stay)) " (docked at the deadline and for ${n(stay!!)} min after it)" else " (docked at the deadline)"
            return when (result) {
                "docked" -> info("Docked in time$whenText")
                "missed" -> bad("Not docked in time$whenText")
                else -> quiet("Docking not checked: ${str(data["reason"]) ?: "nothing to judge it by"}")
            }
        }
        "dock_problem" -> return bad(
            (data["problems"] as? JsonArray)?.mapNotNull { str(it) }?.joinToString(" ")?.ifEmpty { null } ?: "The Dock could not set something on this device.",
        )
        "timeout_started" -> {
            val minutes = num(data["minutes"])
            val warn = num(data["warnMinutes"])
            if (data["extended"] == JsonPrimitive(true)) return info("Made ${minutes?.let(::n) ?: "?"} min longer")
            return info("${if (truthy(minutes)) "Locked for ${n(minutes!!)} min" else "Locked until it is ended"}${if (truthy(warn)) ", after a ${n(warn!!)} min warning" else ""}")
        }
        "timeout_ended" -> return info(
            when (str(data["by"])) {
                "admin" -> "Ended by an admin"
                "pin" -> "Ended on the device with the PIN"
                "time" -> "Its time ran out"
                else -> ""
            },
        )
        "penalty_given" -> return bad(
            if (str(data["type"]) == "restricted_day") {
                "Restricted day for ${str(data["day"]) ?: "the next day"}: only always-on apps work"
            } else {
                "${num(data["minutes"])?.let(::n) ?: "?"} min taken off every daily limit on ${str(data["day"]) ?: "the next day"}"
            },
        )
        "penalty_cancelled" -> return info("An admin took back the ${if (str(data["type"]) == "restricted_day") "restricted day" else "time penalty"} for ${str(data["day"]) ?: "that day"}")
        "token_rotated" -> return info(if (data["serverChanged"] == JsonPrimitive(true)) "The nightly token rotation ran, and the Server's address changed" else "The nightly token rotation ran")
        "live_connected" -> return quiet(if (data["replacedPrevious"] == JsonPrimitive(true)) "The device connected, taking over from an older connection" else "The device connected to the Server")
        "live_disconnected" -> {
            val why = when (str(data["cause"])) {
                "replaced" -> "A newer connection took over"
                "no_pong" -> "The device stopped answering the Server's pings"
                "lost" -> "The connection was lost with no goodbye (the network, or the Guard's process)"
                "removed" -> "The Server dropped it (removed)"
                else -> "The connection was closed"
            }
            val up = num(data["upMs"])
            return quiet("$why${if (up != null) ", after ${duration(up)} connected" else ""}")
        }
        "live_refused" -> {
            val action = str(data["action"])
            val name = when (action) {
                "find_it" -> "Find it"
                "screenshot" -> "Screenshot"
                else -> (action ?: "A live action").replace('_', ' ')
            }
            val seen = num(data["lastSeenMs"])
            return bad("$name ${if (str(data["reason"]) == "timeout") "was sent but not answered in time" else "was refused: the device had no live connection"}${if (seen != null) " (last heard from ${duration(seen)} before)" else ""}")
        }
        "live_opened" -> {
            val fails = num(data["afterFailures"])
            val down = num(data["downMs"])
            return quiet(
                "The live channel opened${if (truthy(fails)) " after ${n(fails!!)} failed ${if (fails == 1.0) "try" else "tries"}" else ""}" +
                    (if (truthy(down)) ", ${duration(down!!)} after it went down" else ""),
            )
        }
        "live_closed" -> return quiet(
            "The live channel closed after ${duration(num(data["upMs"]) ?: 0.0)}" +
                (if (num(data["code"]) != null) " (code ${js(data["code"])}${if (truthy(str(data["reason"]))) ", ${js(data["reason"])}" else ""})" else ""),
        )
        "live_failed" -> return quiet(
            "The live channel could not connect: ${str(data["error"]) ?: "unknown error"}${if (truthy(num(data["httpCode"]))) " (HTTP ${js(data["httpCode"])})" else ""}. Later tries in the same outage are not logged.",
        )
        "service_started" -> {
            val bits = listOfNotNull(
                when (data["screenOn"]) { JsonPrimitive(true) -> "screen on"; JsonPrimitive(false) -> "screen off"; else -> null },
                if (data["doze"] == JsonPrimitive(true)) "in Doze" else null,
                if (data["powerSave"] == JsonPrimitive(true)) "power saving on" else null,
                when (data["batteryExempt"]) { JsonPrimitive(false) -> "NOT exempt from battery optimization"; JsonPrimitive(true) -> "exempt from battery optimization"; else -> null },
                if (data["backgroundRestricted"] == JsonPrimitive(true)) "background restricted" else null,
                if (truthy(str(data["standbyBucket"]))) "standby bucket ${js(data["standbyBucket"])}" else null,
            )
            return info(
                "The Guard service started (${(str(data["reason"]) ?: "unknown").replace('_', ' ')}), version ${num(data["version"])?.let(::n) ?: "?"}" +
                    (if (bits.isNotEmpty()) "; ${bits.joinToString(", ")}" else ""),
            )
        }
        "doze_changed" -> return quiet(if (data["idle"] == JsonPrimitive(true)) "The device went into Doze" else "The device left Doze")
        "power_save_changed" -> return quiet(if (data["on"] == JsonPrimitive(true)) "Power saving turned on" else "Power saving turned off")
        "guard_update_committed" -> return info("Version ${num(data["to"])?.let(::n) ?: "?"} was handed to Android to install (session ${num(data["sessionId"])?.let(::n) ?: "?"})")
        "guard_update_status" -> return info("Android reported status ${num(data["status"])?.let(::n) ?: "?"} for the update${if (truthy(str(data["message"]))) ": ${js(data["message"])}" else ""}")
        "guard_update_session" -> return quiet(
            "Install session ${num(data["sessionId"])?.let(::n) ?: "?"}: ${str(data["event"]) ?: "changed"}" +
                when (data["success"]) { JsonPrimitive(true) -> " (success)"; JsonPrimitive(false) -> " (failed)"; else -> "" },
        )
        "guard_update" -> return info("Installing Guard version ${num(data["to"])?.let(::n) ?: "?"}${if (num(data["from"]) != null) " over version ${js(data["from"])}" else ""}")
        "guard_updated" -> return info("Guard updated to version ${num(data["version"])?.let(::n) ?: "?"}")
        "guard_update_failed" -> return bad("The update to Guard version ${num(data["to"])?.let(::n) ?: "?"} did not install${if (truthy(str(data["reason"]))) ": ${js(data["reason"])}" else ""}")
        "flags_dismissed" -> {
            val kinds = (data["kinds"] as? JsonArray)?.mapNotNull { str(it) }?.joinToString(", ") { it.replace('_', ' ') } ?: ""
            val count = num(data["count"])
            return info("An admin dismissed ${count?.let(::n) ?: "some"} log chain problem${if (count == 1.0) "" else "s"}${if (kinds.isNotEmpty()) " ($kinds)" else ""}. The entries and the flags are kept.")
        }
        "command_ack" -> {
            val status = str(data["status"])
            val what = (str(data["type"]) ?: "command").replace('_', ' ')
            val detail = if (truthy(str(data["detail"]))) ": ${js(data["detail"])}" else ""
            return Described(label, if (status == "done") "Ran $what$detail" else "$what ${status ?: "had no result"}$detail", if (status == "done") EventTone.Info else EventTone.Bad)
        }
        "grant" -> {
            val who = if (truthy(pkg)) app(pkg!!) else "An app"
            val minutes = num(data["minutes"]) ?: 0.0
            when (str(data["action"])) {
                "start" -> return info("$who allowed for ${n(minutes)} min")
                "extend" -> return info("$who extended by ${n(minutes)} min")
                "revoke" -> return info("$who grant ended early")
            }
        }
        "rule_blocked" -> return info("${if (truthy(pkg)) app(pkg!!) else "An app"} blocked by ${RULE_REASONS[str(data["reason"]) ?: ""] ?: "a rule"}")
        "volume_clamped" -> {
            val more = num(data["more"]) ?: 0.0
            val where = if (data["headphones"] == JsonPrimitive(true)) " on headphones" else ""
            return info(
                "Media volume lowered from ${num(data["fromPercent"])?.let(::n) ?: "?"}% to ${num(data["toPercent"])?.let(::n) ?: "?"}%$where (cap ${num(data["capPercent"])?.let(::n) ?: "?"}%)" +
                    (if (more > 0) ", and ${n(more)} more time${if (more == 1.0) "" else "s"} within 30 s" else ""),
            )
        }
        "installs_override" -> return info("Block installs lifted from the PIN screen for ${duration(num(data["durationMs"]) ?: 0.0)}")
        "tamper" -> return bad(tamperText(str(data["kind"]) ?: "", data, app) ?: pairs(data))
    }
    return quiet(pairs(data))
}
