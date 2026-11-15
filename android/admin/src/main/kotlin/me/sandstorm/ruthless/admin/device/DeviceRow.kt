package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * One device as a tile (icon, name, a line of facts, chips for removal pending, "Out of date" and online or docked); tapping
 * it opens the device dialog (live tools, rename, move, remove). [onChanged] runs after anything that changes the data, so
 * the caller reloads. [showOs] adds the Android version to the facts, as the panel's User page does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceRow(device: DeviceCard, onChanged: () -> Unit, modifier: Modifier = Modifier, showOs: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val facts = deviceMeta(device, showOs)
    Card(
        onClick = { open = true },
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DeviceIconBadge(device.icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(device.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (facts.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        facts.forEachIndexed { i, fact ->
                            Text(if (i < facts.lastIndex) "$fact ·" else fact, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                DeviceChips(device, Modifier.padding(top = 6.dp))
            }
        }
    }
    if (open) DeviceDialog(device, onClose = { open = false }, onChanged = onChanged)
}

/** The round icon of a device, as the panel's `device-icon`. */
@Composable
internal fun DeviceIconBadge(icon: String, modifier: Modifier = Modifier) {
    Surface(modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Icon(deviceIcon(icon), contentDescription = null, modifier = Modifier.padding(10.dp))
    }
}
