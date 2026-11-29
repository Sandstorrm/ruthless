package me.sandstorm.ruthless.admin.logs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Dock
import androidx.compose.material.icons.filled.Build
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
    tone == EventTone.Bad -> EventLook(EventKind.Alarm, MaterialShapes.SoftBurst, if (type.startsWith("removal") || type == "device_forgotten") Icons.Filled.PowerOff else Icons.Filled.Error)
    type in APP_TYPES -> EventLook(EventKind.App, MaterialShapes.Cookie9Sided, APP_ICONS[type] ?: Icons.Filled.Apps)
    type == "network_changed" || type.startsWith("live_") -> EventLook(EventKind.Connection, MaterialShapes.Clover4Leaf, if (type == "network_changed") Icons.Filled.Wifi else Icons.Filled.Cloud)
    type == "charging_start" || type == "charging_stop" || type.startsWith("docking") || type == "docked" ->
        EventLook(EventKind.Power, MaterialShapes.Sunny, when (type) {
            "charging_stop" -> Icons.Filled.PowerOff
            "charging_start" -> Icons.Filled.BatteryChargingFull
            else -> Icons.Filled.Dock
        })
    tone == EventTone.Quiet -> EventLook(EventKind.Quiet, MaterialShapes.Puffy, QUIET_ICONS[type] ?: Icons.Filled.Info)
    else -> EventLook(EventKind.System, MaterialShapes.Flower, SYSTEM_ICONS[type] ?: Icons.Filled.Info)
}

/** The look of an event type with nothing else known about it, for the type filter: the types that are always bad get the error shapes. */
fun lookOfType(type: String): EventLook = eventLook(
    type,
    when (type) {
        in BAD_TYPES -> EventTone.Bad
        in QUIET_ICONS.keys, "live_connected", "live_disconnected", "live_opened", "live_closed", "live_failed" -> EventTone.Quiet
        else -> EventTone.Info
    },
)

private val BAD_TYPES = setOf("tamper", "removal_started", "removal_requested", "device_forgotten", "guard_update_failed", "live_refused", "penalty_given")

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

private val QUIET_ICONS: Map<String, ImageVector> = mapOf(
    "heartbeat" to Icons.Filled.Favorite,
    "boot" to Icons.Filled.PowerSettingsNew,
    "doze_changed" to Icons.Filled.Bedtime,
    "power_save_changed" to Icons.Filled.BatterySaver,
    "guard_update_session" to Icons.Filled.SystemUpdate,
)

private val SYSTEM_ICONS: Map<String, ImageVector> = mapOf(
    "policy_applied" to Icons.Filled.Policy,
    "setup" to Icons.Filled.Build,
    "service_started" to Icons.Filled.PlayArrow,
    "guard_update" to Icons.Filled.SystemUpdate,
    "guard_updated" to Icons.Filled.SystemUpdate,
    "guard_update_committed" to Icons.Filled.SystemUpdate,
    "guard_update_status" to Icons.Filled.SystemUpdate,
    "command_ack" to Icons.Filled.Terminal,
    "pin_attempt" to Icons.Filled.Pin,
    "volume_clamped" to Icons.AutoMirrored.Filled.VolumeDown,
    "flags_dismissed" to Icons.Filled.DoneAll,
    "penalty_cancelled" to Icons.AutoMirrored.Filled.Undo,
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
 * color; [solid] turns that around (for a badge that sits on a container of its own family, so it stands out from it).
 */
@Composable
private fun EventKind.badgeColors(solid: Boolean): Pair<Color, Color> = when {
    this == EventKind.Tamper || this == EventKind.Alarm -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.onError
    solid -> onContainer() to container()
    this == EventKind.Quiet -> MaterialTheme.colorScheme.outlineVariant to MaterialTheme.colorScheme.onSurface
    else -> container() to onContainer()
}

/** An event's icon on its shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EventBadge(look: EventLook, modifier: Modifier = Modifier, size: Dp = 52.dp, solid: Boolean = false) {
    val (bg, fg) = look.kind.badgeColors(solid)
    val shape = look.shape.toShape()
    Box(modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        Icon(look.icon, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.48f))
    }
}
