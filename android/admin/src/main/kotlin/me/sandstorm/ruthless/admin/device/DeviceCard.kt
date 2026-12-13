package me.sandstorm.ruthless.admin.device

import kotlinx.serialization.Serializable

/** A timeout on a device (`TimeoutState` in `server/src/lib/timeouts.ts`). [endsAt] null: until it is ended. */
@Serializable
data class TimeoutState(val id: String, val startsAt: Long, val endsAt: Long? = null)

/** A device as the panel's Home page shows it (`DeviceCard` in `server/src/lib/panel.ts`, from `GET /api/admin/overview`). Times are epoch ms. */
@Serializable
data class DeviceCard(
    val id: String,
    val userId: String,
    val name: String,
    val pairedAt: Long,
    val icon: String = "tablet",
    val version: Int? = null,
    val osVersion: String? = null,
    val features: List<String> = emptyList(),
    val lastSeenAt: Long? = null,
    val online: Boolean = false,
    val removalRequestedAt: Long? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val dockingEnabled: Boolean = true,
    val docked: Boolean = false,
    /** What the device still lacks that only a Dock can grant: it was set up or paired without one. */
    val needsDock: List<String> = emptyList(),
    /** What a person has to do on the device, when a Dock that sees it says so. */
    val notice: String? = null,
    /** The timeout that is on for it, if any. */
    val timeout: TimeoutState? = null,
    val outdated: Boolean = false,
    val latestVersion: Int? = null,
)

/** A User with their devices (`UserCard`). `tamperFlags` counts the log-chain problems not yet dismissed. */
@Serializable
data class UserCard(val id: String, val name: String, val devices: List<DeviceCard> = emptyList(), val tamperFlags: Int = 0)

/** `GET /api/admin/overview`. `docks` is left raw: the Home work owns its shape. */
@Serializable
data class Overview(
    val users: List<UserCard> = emptyList(),
    val docks: kotlinx.serialization.json.JsonArray = kotlinx.serialization.json.JsonArray(emptyList()),
    val serverVersion: Int? = null,
)

private val NEEDS = mapOf("usage_access" to "daily time limits and usage history", "screenshots" to "screenshots", "battery" to "staying awake in the background")

/** The names of the devices that cannot count time in apps until they have been on a Dock. */
fun noUsage(devices: List<DeviceCard>): List<String> = devices.filter { "usage_access" in it.needsDock }.map { it.name }

/** "daily time limits and usage history, screenshots and staying awake in the background", as the panel words it (`lib/needs-dock.ts`). */
fun needsText(missing: List<String>): String {
    val names = missing.map { NEEDS[it] ?: it.replace('_', ' ') }
    return if (names.size < 2) names.joinToString("") else "${names.dropLast(1).joinToString(", ")} and ${names.last()}"
}
