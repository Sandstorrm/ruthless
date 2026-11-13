package me.sandstorm.ruthless.core.command

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.FindItParams

/** Pure parts of the live tools (`find_it`, `current_app`), so they are tested without a tablet. */
object LiveTools {
    const val DEFAULT_FIND_IT_SECONDS = 20
    const val MAX_FIND_IT_SECONDS = 120

    /**
     * How long `find_it` should play: [DEFAULT_FIND_IT_SECONDS] when `seconds` is absent, 0 to stop, else the number
     * given. Null when the parameters are not understood or ask for more than [MAX_FIND_IT_SECONDS].
     */
    fun findItSeconds(params: JsonObject?): Int? {
        if (params == null) return DEFAULT_FIND_IT_SECONDS
        val seconds = try {
            GuardJson.decodeFromJsonElement<FindItParams>(params).seconds
        } catch (e: IllegalArgumentException) {
            return null
        }
        return when {
            seconds == null -> DEFAULT_FIND_IT_SECONDS
            seconds in 0..MAX_FIND_IT_SECONDS -> seconds
            else -> null
        }
    }

    /** The ack detail of `current_app`: `{"app": package or null, "label": name, "screenOn": bool}` (schema: Command). */
    fun currentAppDetail(app: String?, label: String?, screenOn: Boolean): String = buildJsonObject {
        put("app", if (app == null) JsonNull else JsonPrimitive(app))
        if (label != null) put("label", JsonPrimitive(label))
        put("screenOn", JsonPrimitive(screenOn))
    }.toString()

    /**
     * Which app is in front, from usage events in time order (`resumed` true for an activity coming to the front,
     * false for one leaving it). The last resumed package stays until it is the one that pauses.
     */
    fun foreground(events: List<Pair<String, Boolean>>): String? {
        var current: String? = null
        for ((pkg, resumed) in events) {
            if (resumed) current = pkg else if (current == pkg) current = null
        }
        return current
    }
}
