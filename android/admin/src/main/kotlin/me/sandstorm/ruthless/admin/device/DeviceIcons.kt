package me.sandstorm.ruthless.admin.device

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.ui.graphics.vector.ImageVector

/** The kinds of device the panel offers (`DEVICE_ICONS` in `server/src/lib/device-icons.ts`), in its order. */
val DEVICE_KINDS = listOf("phone", "tablet", "laptop", "desktop")

/** The words for each kind. */
fun deviceKindLabel(kind: String): String = when (kind) {
    "phone" -> "Phone"
    "laptop" -> "Laptop"
    "desktop" -> "Desktop"
    else -> "Tablet"
}

/** The Material icon for a device's `icon`; an unknown one is a tablet, as the panel's default. */
fun deviceIcon(kind: String): ImageVector = when (kind) {
    "phone" -> Icons.Filled.PhoneAndroid
    "laptop" -> Icons.Filled.Laptop
    "desktop" -> Icons.Filled.DesktopWindows
    else -> Icons.Filled.TabletAndroid
}
