package me.sandstorm.ruthless.admin.alerts

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * One alert as the Server sends it (`server/src/lib/alerts.ts`): an `event: alert` of `GET /api/admin/alerts/stream`, or an
 * element of `GET /api/admin/alerts`. [id] only ever increases, and is what the stream resumes from.
 */
@Serializable
data class AlertDto(
    val id: Long,
    val kind: String,
    val category: String? = null,
    val title: String,
    val text: String,
    val userId: String? = null,
    val deviceId: String? = null,
    val dockId: String? = null,
    val createdAt: Long = 0,
    val data: JsonObject? = null,
)

/** How loud a category's notifications are. Mapped to Android's importance levels where the channels are made. */
enum class AlertImportance { High, Default, Low }

/**
 * The kinds of alert, grouped into the categories the user can switch on and off. Each has its own notification channel, so
 * Android's own settings can tune them too. The ids are the Server's (`ALERT_KINDS` in `alerts.ts`).
 */
enum class AlertCategory(val id: String, val label: String, val description: String, val importance: AlertImportance) {
    Tamper("tamper", "Tamper signs", "The Guard saw a clock change, a blocked app opening, debugging switched on and similar.", AlertImportance.High),
    Docking("docking", "Docking", "A device was not docked at its deadline, and the penalty it earned.", AlertImportance.Default),
    Logs("logs", "Log problems", "A device's log chain has a gap or does not check out.", AlertImportance.Default),
    Setup("setup", "Setting up devices", "A Dock found a new device to set up, or one that needs its accounts cleared.", AlertImportance.Default),
    Connection("connection", "Lost devices", "A device has not been seen for a day.", AlertImportance.Low);

    companion object {
        fun fromId(id: String?): AlertCategory? = entries.firstOrNull { it.id == id }

        /** The category of an alert: the one the Server named, else the one its kind belongs to, else Setup. */
        fun of(alert: AlertDto): AlertCategory = fromId(alert.category) ?: when (alert.kind) {
            "tamper" -> Tamper
            "docking_missed" -> Docking
            "log_chain" -> Logs
            "device_offline" -> Connection
            else -> Setup
        }
    }
}
