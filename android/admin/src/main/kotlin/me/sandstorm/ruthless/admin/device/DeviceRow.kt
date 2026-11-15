package me.sandstorm.ruthless.admin.device

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Contract for the Home and User screens: one device as a tile (icon, name, online dot, battery, docked, "Out of date"
 * chips); tapping it opens the device dialog (live tools, rename, move, remove). [onChanged] runs after anything that
 * changes the data, so the caller reloads. The Devices work replaces this stub; keep this signature.
 */
@Composable
fun DeviceRow(device: DeviceCard, onChanged: () -> Unit, modifier: Modifier = Modifier) {
    Text(device.name, modifier)
}
