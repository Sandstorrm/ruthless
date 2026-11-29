package me.sandstorm.ruthless.admin.logs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PowerOff
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon

// What an event looks like in the list: a color family, a shape and an icon chosen from its type, so a tamper sign is a
// sharp red burst, app use a secondary cookie, the connection a tertiary clover, charging and docking a primary sun.

/** The family an event belongs to. It decides the badge's shape and the colors. */
enum class EventKind { Tamper, Alarm, App, Connection, Power, System, Quiet }

class EventLook(val kind: EventKind, val shape: RoundedPolygon, val icon: ImageVector)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun eventLook(type: String, tone: EventTone): EventLook = when {
    type == "tamper" -> EventLook(EventKind.Tamper, MaterialShapes.Burst, Icons.Filled.Warning)
    tone == EventTone.Bad -> EventLook(EventKind.Alarm, MaterialShapes.Boom, if (type.startsWith("removal") || type == "device_forgotten") Icons.Filled.PowerOff else Icons.Filled.Error)
    type in APP_TYPES -> EventLook(EventKind.App, MaterialShapes.Cookie9Sided, APP_ICONS[type] ?: Icons.Filled.Apps)
    type == "network_changed" || type.startsWith("live_") -> EventLook(EventKind.Connection, MaterialShapes.Clover4Leaf, if (type == "network_changed") Icons.Filled.Wifi else Icons.Filled.Cloud)
    type == "charging_start" || type == "charging_stop" || type.startsWith("docking") || type == "docked" ->
        EventLook(EventKind.Power, MaterialShapes.Sunny, if (type == "charging_stop") Icons.Filled.PowerOff else Icons.Filled.BatteryChargingFull)
    tone == EventTone.Quiet -> EventLook(EventKind.Quiet, MaterialShapes.Puffy, if (type == "heartbeat") Icons.Filled.Favorite else Icons.Filled.Info)
    else -> EventLook(EventKind.System, MaterialShapes.Flower, SYSTEM_ICONS[type] ?: Icons.Filled.Info)
}

private val APP_TYPES = setOf("app_usage", "app_installed", "app_removed", "app_blocked_attempt", "grant", "rule_blocked", "installs_override")

private val APP_ICONS: Map<String, ImageVector> = mapOf(
    "app_usage" to Icons.Filled.Apps,
    "app_installed" to Icons.Filled.Download,
    "app_removed" to Icons.Filled.Delete,
    "app_blocked_attempt" to Icons.Filled.Block,
    "rule_blocked" to Icons.Filled.Block,
    "grant" to Icons.Filled.Timer,
    "installs_override" to Icons.Filled.LockOpen,
)

private val SYSTEM_ICONS: Map<String, ImageVector> = mapOf(
    "boot" to Icons.Filled.PowerSettingsNew,
    "screen_on" to Icons.Filled.Smartphone,
    "screen_off" to Icons.Filled.Smartphone,
    "token_rotated" to Icons.Filled.Key,
    "device_renamed" to Icons.Filled.Edit,
    "device_moved" to Icons.Filled.SwapHoriz,
)

/** The strong color of the kind: label text on a card, and the badge when it sits on a container of its own color. */
@Composable
fun EventKind.accent(): Color = with(MaterialTheme.colorScheme) {
    when (this@accent) {
        EventKind.Tamper, EventKind.Alarm -> error
        EventKind.App -> secondary
        EventKind.Connection -> tertiary
        EventKind.Power, EventKind.System -> primary
        EventKind.Quiet -> onSurfaceVariant
    }
}

/** The soft container of the kind, used for a header. */
@Composable
fun EventKind.container(): Color = with(MaterialTheme.colorScheme) {
    when (this@container) {
        EventKind.Tamper, EventKind.Alarm -> errorContainer
        EventKind.App -> secondaryContainer
        EventKind.Connection -> tertiaryContainer
        EventKind.Power, EventKind.System -> primaryContainer
        EventKind.Quiet -> surfaceContainerHighest
    }
}

@Composable
fun EventKind.onContainer(): Color = with(MaterialTheme.colorScheme) {
    when (this@onContainer) {
        EventKind.Tamper, EventKind.Alarm -> onErrorContainer
        EventKind.App -> onSecondaryContainer
        EventKind.Connection -> onTertiaryContainer
        EventKind.Power, EventKind.System -> onPrimaryContainer
        EventKind.Quiet -> onSurface
    }
}

/**
 * The badge's colors. Error kinds are always solid, since their cards are already error containers. Others are a container
 * color, or the solid accent when [solid] (for a badge that sits on a container of its own family).
 */
@Composable
private fun EventKind.badgeColors(solid: Boolean): Pair<Color, Color> = with(MaterialTheme.colorScheme) {
    when (this@badgeColors) {
        EventKind.Tamper, EventKind.Alarm -> error to onError
        EventKind.App -> if (solid) secondary to onSecondary else secondaryContainer to onSecondaryContainer
        EventKind.Connection -> if (solid) tertiary to onTertiary else tertiaryContainer to onTertiaryContainer
        EventKind.Power, EventKind.System -> if (solid) primary to onPrimary else primaryContainer to onPrimaryContainer
        EventKind.Quiet -> if (solid) outline to surface else surfaceContainerHighest to onSurfaceVariant
    }
}

/** An event's icon on its shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EventBadge(look: EventLook, modifier: Modifier = Modifier, size: Dp = 52.dp, solid: Boolean = false) {
    val (bg, fg) = look.kind.badgeColors(solid)
    val shape = remember(look) { look.shape.toShape() }
    Box(modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        Icon(look.icon, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.48f))
    }
}
