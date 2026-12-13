package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** What a status chip means; each has its own color: online is primary, docked tertiary, a warning is error-tinted, busy secondary and offline quiet. */
internal enum class ChipKind { Neutral, Online, Docked, Warn, Busy }

/** A rounded status pill in the color of its [kind]: [dot] adds the live dot. */
@Composable
internal fun StatusChip(text: String, kind: ChipKind = ChipKind.Neutral, dot: Boolean = false, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (kind) {
        ChipKind.Online -> scheme.primary to scheme.onPrimary
        // The "on container" pair, not the accent: the docked header is the tertiary container, which can be very bright.
        ChipKind.Docked -> scheme.onTertiaryContainer to scheme.tertiaryContainer
        ChipKind.Warn -> scheme.errorContainer to scheme.onErrorContainer
        ChipKind.Busy -> scheme.secondary to scheme.onSecondary
        ChipKind.Neutral -> scheme.onSurface.copy(alpha = 0.12f) to scheme.onSurface
    }
    Surface(modifier, shape = CircleShape, color = bg, contentColor = fg) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot) Box(Modifier.padding(end = 8.dp).size(8.dp).clip(CircleShape).background(LocalContentColor.current))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** "Docked", "Online" or "Offline". */
internal fun presenceText(d: DeviceCard): String = if (d.online) (if (d.docked) "Docked" else "Online") else "Offline"

/**
 * The battery as a small pill: a short bar (wavy while charging, flat otherwise, error-colored when it is nearly empty)
 * and the percentage.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BatteryPill(percent: Int, charging: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val level by animateFloatAsState((percent / 100f).coerceIn(0f, 1f), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "battery")
    val low = percent <= 15 && !charging
    Surface(
        modifier.semantics(mergeDescendants = true) { contentDescription = "Battery $percent%${if (charging) ", charging" else ""}" },
        // Opaque, so it reads on any card or header color.
        shape = CircleShape, color = scheme.surfaceContainerLowest, contentColor = scheme.onSurface,
    ) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (charging) Icon(Icons.Filled.Bolt, contentDescription = null, Modifier.size(16.dp), tint = scheme.primary)
            LinearWavyProgressIndicator(
                progress = { level },
                modifier = Modifier.width(44.dp),
                color = if (low) scheme.error else scheme.primary,
                trackColor = scheme.onSurface.copy(alpha = 0.16f),
                amplitude = { if (charging) 1f else 0f },
                stopSize = 0.dp,
                // A still wave: a list of devices must not animate for ever.
                waveSpeed = 0.dp,
            )
            Text("$percent%", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * The chips of a device: Removal pending, Out of date, whether it is online or docked, and the battery. In the tile (as the
 * panel's `DeviceRow`) the warnings come first; in the dialog's header ([withBattery]) the presence and battery come first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceChips(d: DeviceCard, modifier: Modifier = Modifier, withBattery: Boolean = false) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        val presence = @Composable { StatusChip(presenceText(d), if (!d.online) ChipKind.Neutral else if (d.docked) ChipKind.Docked else ChipKind.Online, dot = d.online) }
        val pending = @Composable { if (d.removalRequestedAt != null) StatusChip("Removal pending", ChipKind.Warn) }
        val outdated = @Composable { if (d.outdated) StatusChip("Out of date", ChipKind.Warn) }
        val needsDock = @Composable { if (d.needsDock.isNotEmpty()) StatusChip("Needs a Dock", ChipKind.Warn) }
        val needsYou = @Composable { if (d.notice != null) StatusChip("Needs you", ChipKind.Warn) }
        val timeout = @Composable { if (d.timeout != null && (d.timeout.endsAt == null || d.timeout.endsAt > System.currentTimeMillis())) StatusChip("In timeout", ChipKind.Warn) }
        val battery = @Composable { d.batteryPercent?.let { BatteryPill(it, d.charging == true) } }
        if (withBattery) {
            presence()
            battery()
            outdated()
            needsDock()
            needsYou()
            pending()
        } else {
            pending()
            outdated()
            needsDock()
            needsYou()
            timeout()
            presence()
            battery()
        }
    }
}
