package me.sandstorm.ruthless.guard

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * The Guard's time (spec: Features > Clock trust). Reads the three Android clocks and hands them to the core
 * [me.sandstorm.ruthless.core.rules.TrustedClock], so timers, grants and the log follow server time plus uptime
 * and not whatever the wall clock says.
 */
object GuardClock {
    private fun bootCount(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun now(context: Context): Long =
        GuardStore(context).trustedClock.now(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount(context))

    /** The server said it is [serverMs]. */
    fun anchor(context: Context, serverMs: Long) =
        GuardStore(context).trustedClock.anchor(serverMs, SystemClock.elapsedRealtime(), bootCount(context))
}
