package me.sandstorm.ruthless.guard

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager

/**
 * What the tablet's power management says about the Guard right now, for the `service_started` entry: the things that
 * decide whether a background process keeps its connection while the screen is off. Each value is skipped when Android
 * will not say, and nothing here may throw.
 */
object PowerState {
    fun snapshot(context: Context): Array<Pair<String, Any?>> {
        val power = context.getSystemService(PowerManager::class.java)
        return listOfNotNull(
            safe { "screenOn" to power.isInteractive },
            safe { "doze" to power.isDeviceIdleMode },
            safe { "powerSave" to power.isPowerSaveMode },
            safe { "batteryExempt" to power.isIgnoringBatteryOptimizations(context.packageName) },
            safe { "backgroundRestricted" to context.getSystemService(ActivityManager::class.java).isBackgroundRestricted },
            safe { "standbyBucket" to bucketName(context.getSystemService(UsageStatsManager::class.java).appStandbyBucket) },
        ).toTypedArray()
    }

    private inline fun <T> safe(block: () -> T): T? = try { block() } catch (e: RuntimeException) { null }

    /**
     * The names Android gives the app standby buckets, from most to least freedom to run in the background. Exempted (5)
     * and never (50) are hidden constants, so the numbers are written out.
     */
    fun bucketName(bucket: Int): String = when (bucket) {
        5 -> "exempted"
        UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "active"
        UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "working_set"
        UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "frequent"
        UsageStatsManager.STANDBY_BUCKET_RARE -> "rare"
        UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> "restricted"
        50 -> "never"
        else -> bucket.toString()
    }
}

/**
 * Keeps count of a stretch without the live channel, so the log says what it needs to and no more: the first failed try
 * is written down, the ones after it (every pause up to a minute, for as long as it lasts) are only counted, and the
 * connection that ends the stretch says how many there were and how long it took.
 */
class OutageTracker(private val now: () -> Long) {
    private var failures = 0
    private var downSince: Long? = null

    /** The channel was up and has ended: from here on it is down. */
    fun dropped() {
        if (downSince == null) downSince = now()
    }

    /** A try to connect failed. True for the first of a stretch, which is the one to write down. */
    fun failed(): Boolean {
        if (downSince == null) downSince = now()
        failures++
        return failures == 1
    }

    /** The channel opened. Returns how many tries failed and how long it was down (null when it was never down), and starts over. */
    fun opened(): Pair<Int, Long?> {
        val result = failures to downSince?.let { now() - it }
        failures = 0
        downSince = null
        return result
    }
}
