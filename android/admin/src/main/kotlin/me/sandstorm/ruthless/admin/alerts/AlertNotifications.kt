package me.sandstorm.ruthless.admin.alerts

import me.sandstorm.ruthless.admin.Route

/** Where tapping a notification goes. Carried to `MainActivity` as intent extras, see [AlertIntents]. */
data class AlertTarget(val route: String, val userId: String? = null)

/** What a notification says and where it goes, with nothing Android in it so it can be tested. [AlertNotifier] turns it into a `Notification`. */
data class NotificationSpec(
    val channelId: String,
    val notificationId: Int,
    val category: AlertCategory,
    val title: String,
    val text: String,
    val target: AlertTarget,
    val whenMs: Long,
)

/**
 * The extras a notification's intent to `MainActivity` carries, and how to read them back into a [Route]:
 * `route` is one of "home", "user" (needs `userId`) or "logs" (`userId` optional, filters the Logs page to that User).
 */
object AlertIntents {
    const val EXTRA_ROUTE = "alert_route"
    const val EXTRA_USER_ID = "alert_user_id"
    const val ROUTE_HOME = "home"
    const val ROUTE_USER = "user"
    const val ROUTE_LOGS = "logs"

    /** The page the extras name. Null when there are none, or they do not name a page. */
    fun routeOf(route: String?, userId: String?): Route? = when (route) {
        ROUTE_HOME -> Route.Home
        ROUTE_USER -> if (userId.isNullOrEmpty()) Route.Home else Route.User(userId)
        ROUTE_LOGS -> Route.Logs(userId?.takeIf { it.isNotEmpty() })
        else -> null
    }
}

object AlertNotifications {
    fun channelId(category: AlertCategory) = "alerts_${category.id}"

    /** The channel of the quiet notification the service itself shows. */
    const val SERVICE_CHANNEL = "alerts_service"

    /** The page that answers an alert: tamper and chain problems open Logs (the User's), a missed dock or a lost device the User's page, setup alerts Home (where "Set up tablet" sits). */
    fun targetOf(alert: AlertDto): AlertTarget = when (alert.kind) {
        "tamper", "log_chain" -> AlertTarget(AlertIntents.ROUTE_LOGS, alert.userId)
        "docking_missed", "device_offline" -> if (alert.userId.isNullOrEmpty()) AlertTarget(AlertIntents.ROUTE_HOME) else AlertTarget(AlertIntents.ROUTE_USER, alert.userId)
        else -> AlertTarget(AlertIntents.ROUTE_HOME)
    }

    /** Android wants an Int. The Server's ids are small and only grow, so the id is the notification's id: one alert, one notification, and a repeat replaces itself. */
    fun notificationId(alertId: Long): Int = (alertId % Int.MAX_VALUE).toInt()

    /** The notification for [alert], or null when its category is switched off. */
    fun specFor(alert: AlertDto, categoryEnabled: (AlertCategory) -> Boolean): NotificationSpec? {
        val category = AlertCategory.of(alert)
        if (!categoryEnabled(category)) return null
        return NotificationSpec(
            channelId = channelId(category),
            notificationId = notificationId(alert.id),
            category = category,
            title = alert.title,
            text = alert.text,
            target = targetOf(alert),
            whenMs = alert.createdAt,
        )
    }
}
