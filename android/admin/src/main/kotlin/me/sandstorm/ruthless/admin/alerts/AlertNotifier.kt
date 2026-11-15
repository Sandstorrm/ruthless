package me.sandstorm.ruthless.admin.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import me.sandstorm.ruthless.admin.MainActivity
import me.sandstorm.ruthless.admin.R

/** Makes the notification channels and raises notifications. The wording and the target come from [AlertNotifications]; this is only the Android side. */
object AlertNotifier {
    /** The id of the service's own notification. Alert notifications use the alert ids, which start at 1, so this stays clear of them. */
    const val SERVICE_NOTIFICATION_ID = Int.MAX_VALUE

    /** The notification id the test button uses. */
    private const val TEST_NOTIFICATION_ID = Int.MAX_VALUE - 1

    fun canNotify(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** One channel per category (tamper is high importance, so it comes up on screen), and a quiet one for the service. Safe to call again. */
    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(AlertNotifications.SERVICE_CHANNEL, "Alert connection", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The quiet notification that shows the app is listening for alerts."
                setShowBadge(false)
            },
        )
        for (c in AlertCategory.entries) {
            val importance = when (c.importance) {
                AlertImportance.High -> NotificationManager.IMPORTANCE_HIGH
                AlertImportance.Default -> NotificationManager.IMPORTANCE_DEFAULT
                AlertImportance.Low -> NotificationManager.IMPORTANCE_LOW
            }
            nm.createNotificationChannel(NotificationChannel(AlertNotifications.channelId(c), c.label, importance).apply { description = c.description })
        }
    }

    /** Raises the notification for [spec]. Does nothing without the permission. */
    fun post(context: Context, spec: NotificationSpec) {
        if (!canNotify(context)) return
        val n = Notification.Builder(context, spec.channelId)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(spec.title)
            .setContentText(spec.text)
            .setStyle(Notification.BigTextStyle().bigText(spec.text))
            .setCategory(Notification.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(open(context, spec.notificationId, spec.target))
            .apply { if (spec.whenMs > 0) setWhen(spec.whenMs).setShowWhen(true) }
            .build()
        context.getSystemService(NotificationManager::class.java).notify(spec.notificationId, n)
    }

    /**
     * A notification made here, with no Server: it shows that notifications are allowed and how an alert looks. It uses the
     * tamper channel, the loudest, so it also shows whether those come up on screen.
     */
    fun postTest(context: Context) {
        ensureChannels(context)
        post(
            context,
            NotificationSpec(
                channelId = AlertNotifications.channelId(AlertCategory.Tamper),
                notificationId = TEST_NOTIFICATION_ID,
                category = AlertCategory.Tamper,
                title = "Test notification",
                text = "This is how an alert arrives. Tamper alerts use this channel.",
                target = AlertTarget(AlertIntents.ROUTE_HOME),
                whenMs = System.currentTimeMillis(),
            ),
        )
    }

    /** The quiet, ongoing notification a foreground service must show. Low importance, no sound, opens the app. */
    fun serviceNotification(context: Context, text: String): Notification =
        Notification.Builder(context, AlertNotifications.SERVICE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle("Listening for alerts")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(open(context, SERVICE_NOTIFICATION_ID, AlertTarget(AlertIntents.ROUTE_HOME)))
            .build()

    private fun open(context: Context, requestCode: Int, target: AlertTarget): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(AlertIntents.EXTRA_ROUTE, target.route)
            .apply { target.userId?.let { putExtra(AlertIntents.EXTRA_USER_ID, it) } }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
