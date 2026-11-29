package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.onContainer

/**
 * One device as a bold tonal card (a shape badge with its icon, the name, a line of facts, chips for removal pending, "Out
 * of date", online or docked, and the battery); tapping it opens the device dialog (live tools, rename, move, remove). The
 * card wears the device's state: primary when online, tertiary when docked, quiet when offline. [onChanged] runs after
 * anything that changes the data, so the caller reloads. [showOs] adds the Android version to the facts, as the panel's
 * User page does.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceRow(device: DeviceCard, onChanged: () -> Unit, modifier: Modifier = Modifier, showOs: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    // The battery is a pill among the chips, so it is left out of the facts.
    val facts = deviceMeta(device.copy(batteryPercent = null, charging = null), showOs)
    val tone = deviceTone(device)
    ExpressiveCard(onClick = { open = true }, modifier = modifier.fillMaxWidth(), tone = tone, contentPadding = PaddingValues(20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DeviceIconBadge(device, size = 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(device.name, style = MaterialTheme.typography.titleLargeEmphasized)
                if (facts.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        facts.forEachIndexed { i, fact ->
                            Text(if (i < facts.lastIndex) "$fact ·" else fact, style = MaterialTheme.typography.bodyMedium, color = tone.onContainer().copy(alpha = 0.8f))
                        }
                    }
                }
                DeviceChips(device, Modifier.padding(top = 10.dp))
            }
        }
    }
    if (open) DeviceDialog(device, onClose = { open = false }, onChanged = onChanged)
}

/** The tone a device wears: primary online, tertiary docked, quiet offline. */
internal fun deviceTone(d: DeviceCard): Tone = if (!d.online) Tone.Neutral else if (d.docked) Tone.Tertiary else Tone.Primary

/**
 * The icon of a device on its own shape (picked by the device's id, so it is the same everywhere). The badge's color differs
 * from the surface it sits on: a primary badge on a primary card, a secondary one on a quiet card.
 */
@Composable
internal fun DeviceIconBadge(device: DeviceCard, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 48.dp, onHero: Boolean = false) {
    val card = deviceTone(device)
    val tone = if (onHero) when (card) { Tone.Primary -> Tone.Tertiary; Tone.Tertiary -> Tone.Primary; else -> Tone.Secondary } else if (card == Tone.Neutral) Tone.Secondary else card
    ShapeBadge(device.id, tone, modifier, size) {
        Icon(deviceIcon(device.icon), contentDescription = null, Modifier.size(size * 0.5f), tint = tone.onContainer())
    }
}

/** The icon of a device kind on a shape, when there is no device yet (a tablet the Dock found, a pairing in progress). */
@Composable
internal fun DeviceIconBadge(kind: String, tone: Tone, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 48.dp) {
    ShapeBadge(kind + tone.name, tone, modifier, size) {
        Icon(deviceIcon(kind), contentDescription = null, Modifier.size(size * 0.5f), tint = tone.onContainer())
    }
}
