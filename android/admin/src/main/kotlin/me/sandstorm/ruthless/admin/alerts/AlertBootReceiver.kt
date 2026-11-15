package me.sandstorm.ruthless.admin.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts [AlertService] after boot and after the app was updated (an update stops its services), when alerts are on and the user is signed in. */
class AlertBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) AlertController.sync(context)
    }
}
