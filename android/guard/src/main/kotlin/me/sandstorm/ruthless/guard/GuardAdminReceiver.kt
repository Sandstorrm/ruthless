package me.sandstorm.ruthless.guard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

class GuardAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        GuardService.start(context)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        EventLog.record(context, "tamper", "kind" to "admin_disabled")
    }
}

/** Device Owner helpers. The Guard becomes Device Owner through `adb shell dpm set-device-owner` (plan step 8). */
class DeviceOwner(private val context: Context) {
    val dpm: DevicePolicyManager = context.getSystemService(DevicePolicyManager::class.java)
    val admin: ComponentName = ComponentName(context, GuardAdminReceiver::class.java)
    val isOwner: Boolean get() = dpm.isDeviceOwnerApp(context.packageName)
}
