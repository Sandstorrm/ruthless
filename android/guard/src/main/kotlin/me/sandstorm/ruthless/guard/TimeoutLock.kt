package me.sandstorm.ruthless.guard

import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.util.Log
import me.sandstorm.ruthless.core.model.TimeoutSettings
import me.sandstorm.ruthless.core.policy.EffectiveTimeout
import me.sandstorm.ruthless.core.rules.TimeoutPhase
import me.sandstorm.ruthless.core.rules.timeoutPhase

private const val TAG = "GuardTimeout"
private const val CHANNEL = "timeout"
private const val WARNING_ID = 2

/** Android's own dialer for emergency numbers only, and the screens a call shows on. */
const val EMERGENCY_DIAL_ACTION = "com.android.phone.EmergencyDialer.DIAL"
private val CALL_PACKAGES = listOf("com.android.phone", "com.android.server.telecom", "com.android.incallui", "com.samsung.android.incallui")

/** The power menu, the status bar's clock and battery, and the device's own screen lock stay; everything else does not. */
private const val FEATURES = DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or
    DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD

/** The apps the locked screen offers. [dialer] is the Phone app, null on a device without one. */
fun timeoutApps(allow: TimeoutSettings.Allow, dialer: String?, alwaysOn: Collection<String>): List<String> = when (allow) {
    TimeoutSettings.Allow.NONE, TimeoutSettings.Allow.EMERGENCY -> emptyList()
    TimeoutSettings.Allow.PHONE -> listOfNotNull(dialer)
    TimeoutSettings.Allow.ALWAYS -> (listOfNotNull(dialer) + alwaysOn).distinct()
}

/**
 * What Android lets run while locked: the Guard, what it offers, and everything a call needs, whatever is offered, so a
 * call that comes in can be answered.
 */
fun timeoutPackages(own: String, offered: Collection<String>, call: Collection<String>): Set<String> = buildSet { add(own); addAll(offered); addAll(call) }

/**
 * The Guard's side of a timeout (`timeout` in the bundle): the device held in Android's lock task mode on
 * [TimeoutActivity]. Device Owner only. It works from the cached bundle, so it holds offline and after a restart.
 */
class TimeoutLock(private val context: Context, private val store: GuardStore = GuardStore(context)) {
    private val owner = DeviceOwner(context)
    private val pm get() = context.packageManager
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    fun phase(): TimeoutPhase {
        val bundle = store.loadBundle() ?: return TimeoutPhase.Off
        if (bundle.removalRequested == true) return TimeoutPhase.Off
        return timeoutPhase(bundle.timeout, store.timeoutDismissed, GuardClock.now(context))
    }

    fun settings(): EffectiveTimeout = store.loadBundle()?.let { effectivePolicy(it).timeout } ?: EffectiveTimeout()

    fun dialer(): String? = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    /** The apps to offer, those that can be opened. */
    fun apps(): List<String> {
        val bundle = store.loadBundle() ?: return emptyList()
        val policy = effectivePolicy(bundle)
        return timeoutApps(policy.timeout.allow, dialer(), policy.alwaysOnApps).filter { pm.getLaunchIntentForPackage(it) != null }
    }

    /**
     * Brings the device in line with the timeout: locks, warns or lets go. Cheap to call often. [show] brings the locked
     * screen to the front even if the device is already locked, for when the screen has just come on.
     */
    fun apply(show: Boolean = false) = synchronized(lock) {
        if (!owner.isOwner) return@synchronized
        try {
            when (val phase = phase()) {
                is TimeoutPhase.Locked -> hold(show)
                is TimeoutPhase.Warning -> { unlock(); warn(phase) }
                TimeoutPhase.Off -> release()
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not apply the timeout", e)
        }
    }

    private fun hold(show: Boolean) {
        notifications.cancel(WARNING_ID)
        val call = CALL_PACKAGES + listOfNotNull(dialer(), pm.resolveActivity(Intent(EMERGENCY_DIAL_ACTION), PackageManager.ResolveInfoFlags.of(0))?.activityInfo?.packageName)
        val allowed = timeoutPackages(context.packageName, apps(), call)
        if (owner.dpm.getLockTaskPackages(owner.admin).toSet() != allowed) {
            owner.dpm.setLockTaskFeatures(owner.admin, FEATURES)
            owner.dpm.setLockTaskPackages(owner.admin, allowed.toTypedArray())
        }
        val locked = context.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        if (show || !locked) {
            context.startActivity(
                Intent(context, TimeoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle(),
            )
        }
    }

    /** Lets the device go and takes down the warning. */
    fun release() = synchronized(lock) {
        if (!owner.isOwner) return@synchronized
        notifications.cancel(WARNING_ID)
        unlock()
    }

    /** Taking the packages off the list ends lock task mode at once. The warning, if one is up, stays. */
    private fun unlock() {
        if (owner.dpm.getLockTaskPackages(owner.admin).isEmpty()) return
        owner.dpm.setLockTaskPackages(owner.admin, emptyArray())
        // Ended from the panel or by the PIN is logged where that happens; running out is only known here.
        val ends = store.loadBundle()?.timeout?.endsAt
        if (ends != null && GuardClock.now(context) >= ends) EventLog.record(context, "timeout_ended", "by" to "time")
    }

    /** One notification per timeout, counting down to the moment it locks. */
    private fun warn(phase: TimeoutPhase.Warning) {
        if (warned == phase.id) return
        warned = phase.id
        val left = phase.locksAt - GuardClock.now(context)
        val message = settings().message.ifBlank { context.getString(R.string.timeout_message) }
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.timeout_channel), NotificationManager.IMPORTANCE_HIGH))
        notifications.notify(
            WARNING_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_guard)
                .setContentTitle(context.getString(R.string.timeout_soon, (left + 59_999) / 60_000))
                .setContentText(message)
                .setWhen(System.currentTimeMillis() + left)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setOngoing(true)
                .build(),
        )
    }

    private companion object {
        val lock = Any()
        /** The id last warned about, so it is said once. */
        @Volatile var warned: String? = null
    }
}
