package me.sandstorm.ruthless.admin.device

import kotlinx.serialization.Serializable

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
