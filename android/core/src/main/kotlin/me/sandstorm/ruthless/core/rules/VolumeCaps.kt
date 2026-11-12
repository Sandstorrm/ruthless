package me.sandstorm.ruthless.core.rules

import kotlinx.serialization.json.decodeFromJsonElement
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.VolumeCapParams

/** The media volume limits in force, as percents of the stream's range. */
data class VolumeCap(val maxPercent: Int, val headphoneMaxPercent: Int?)

/** Volume cap rules (`volume_cap`, see RULES.md). Pure, so the Guard and the tests share it. */
object VolumeCaps {
    const val TYPE = "volume_cap"

    /**
     * The cap the enabled `volume_cap` rules give. With several, the smallest value of each field wins. A rule whose
     * params cannot be read is ignored. Null when no rule applies.
     */
    fun resolve(rules: List<Rule>): VolumeCap? {
        val params = rules.filter { it.type == TYPE && it.enabled != false }.mapNotNull {
            try {
                GuardJson.decodeFromJsonElement<VolumeCapParams>(it.params)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        if (params.isEmpty()) return null
        return VolumeCap(params.minOf { it.maxPercent.coerceIn(0, 100) }, params.mapNotNull { it.headphoneMaxPercent?.coerceIn(0, 100) }.minOrNull())
    }

    /** The percent that applies now. Headphones use their own cap, never above the normal one, and the normal one when they have none. */
    fun percentFor(cap: VolumeCap, headphones: Boolean): Int =
        if (headphones) minOf(cap.maxPercent, cap.headphoneMaxPercent ?: cap.maxPercent) else cap.maxPercent

    /** The highest volume index [percent] allows on a stream running from [minIndex] to [maxIndex], rounded to the nearest step (a half rounds up). */
    fun maxIndex(percent: Int, minIndex: Int, maxIndex: Int): Int {
        val range = (maxIndex - minIndex).coerceAtLeast(0)
        return minIndex + (2 * percent.coerceIn(0, 100) * range + 100) / 200
    }
}
