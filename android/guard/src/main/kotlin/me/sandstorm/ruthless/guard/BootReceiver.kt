package me.sandstorm.ruthless.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the service after boot (including before first unlock) and after the Guard is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (DeviceOwner(context).isOwner) GuardService.start(context)
    }
}
