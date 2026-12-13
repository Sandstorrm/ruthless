package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.shapeFor
import me.sandstorm.ruthless.admin.ui.springPress
import me.sandstorm.ruthless.admin.ui.OnReopen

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
    var startTab by remember { mutableStateOf<Int?>(null) }
    OnReopen("device:${device.id}") { was -> startTab = was["tab"]?.toIntOrNull(); open = true }
    // The battery is a pill among the chips, so it is left out of the facts.
    val facts = deviceMeta(device.copy(batteryPercent = null, charging = null), showOs)
    val tone = deviceTone(device)
    val interaction = remember { MutableInteractionSource() }
    // Its own surface, not ExpressiveCard: that one thins the tone to 55 %, and a bright container (tertiary in dark mode
    // on some wallpapers) then turns muddy under its dark text.
    Surface(
        onClick = { open = true },
        modifier = modifier.fillMaxWidth().springPress(interaction),
        shape = RoundedCornerShape(32.dp),
        color = tone.container(),
        contentColor = tone.onContainer(),
        interactionSource = interaction,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
                }
            }
            DeviceChips(device)
        }
    }
    if (open) DeviceDialog(device, startTab = startTab, onClose = { open = false; startTab = null }, onChanged = onChanged)
}

/** The tone a device wears: primary online, tertiary docked, quiet offline. */
internal fun deviceTone(d: DeviceCard): Tone = if (!d.online) Tone.Neutral else if (d.docked) Tone.Tertiary else Tone.Primary

/**
 * The icon of a device on its own shape (picked by the device's id, so it is the same everywhere). An online or docked
 * device's badge is a solid accent, so it stands out on its tinted card in both themes; an offline one is quiet. [onHero]
 * is for the sheet's header, whose container is tinted too, so the badge is solid there whatever the state.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DeviceIconBadge(device: DeviceCard, modifier: Modifier = Modifier, size: Dp = 48.dp, onHero: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (deviceTone(device)) {
        Tone.Tertiary -> scheme.onTertiaryContainer to scheme.tertiaryContainer
        Tone.Primary -> scheme.primary to scheme.onPrimary
        else -> if (onHero) scheme.secondary to scheme.onSecondary else scheme.onSurface.copy(alpha = 0.12f) to scheme.onSurfaceVariant
    }
    Box(modifier.size(size).clip(shapeFor(device.id).toShape()).background(bg), contentAlignment = Alignment.Center) {
        Icon(deviceIcon(device.icon), contentDescription = null, Modifier.size(size * 0.5f), tint = fg)
    }
}

/** The icon of a device kind on a shape, when there is no device yet (a tablet the Dock found, a pairing in progress). */
@Composable
internal fun DeviceIconBadge(kind: String, tone: Tone, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    ShapeBadge(kind + tone.name, tone, modifier, size) {
        Icon(deviceIcon(kind), contentDescription = null, Modifier.size(size * 0.5f), tint = tone.onContainer())
    }
}
