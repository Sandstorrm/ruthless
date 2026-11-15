package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box

internal enum class Tone { Neutral, Ok, Warn }

/** A small status pill like the panel's `chip`: [Tone.Ok] is green-ish, [Tone.Warn] stands out, [dot] adds the live dot. */
@Composable
internal fun StatusChip(text: String, tone: Tone = Tone.Neutral, dot: Boolean = false, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        Tone.Ok -> scheme.primaryContainer to scheme.onPrimaryContainer
        Tone.Warn -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        Tone.Neutral -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Surface(modifier, shape = CircleShape, color = bg, contentColor = fg) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot) Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(LocalContentColor.current))
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** "Docked", "Online" or "Offline". */
internal fun presenceText(d: DeviceCard): String = if (d.online) (if (d.docked) "Docked" else "Online") else "Offline"

/**
 * The chips of a device: Removal pending, Out of date, and whether it is online or docked. In the tile (as the panel's
 * `DeviceRow`) the warnings come first; in the dialog's header ([withBattery]) the presence and battery come first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceChips(d: DeviceCard, modifier: Modifier = Modifier, withBattery: Boolean = false) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val presence = @Composable { StatusChip(presenceText(d), if (d.online) Tone.Ok else Tone.Neutral, dot = d.online) }
        val pending = @Composable { if (d.removalRequestedAt != null) StatusChip("Removal pending", Tone.Warn) }
        val outdated = @Composable { if (d.outdated) StatusChip("Out of date", Tone.Warn) }
        if (withBattery) {
            presence()
            d.batteryPercent?.let { StatusChip("$it%${if (d.charging == true) " charging" else ""}") }
            outdated()
            pending()
        } else {
            pending()
            outdated()
            presence()
        }
    }
}
