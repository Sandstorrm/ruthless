package me.sandstorm.ruthless.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the service after boot (including before first unlock) and after the Guard is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!DeviceOwner(context).isOwner) return
        val reason = when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> "locked_boot"
            Intent.ACTION_BOOT_COMPLETED -> "boot"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "package_replaced"
            else -> "other"
        }
        GuardService.start(context, reason)
    }
}
