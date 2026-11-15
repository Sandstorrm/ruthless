package me.sandstorm.ruthless.guard

import android.content.Context
import android.provider.Settings
import android.util.Log
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.policy.mergePolicy

private const val TAG = "GuardUsbDebugging"

/**
 * Whether the Guard keeps USB debugging switched on. The Docks do their work over it (pairing, updates, grants, the
 * battery exemption), so it stays on unless the policy forbids it (`allowUsbDebugging`, true unless set otherwise).
 * Before the first policy arrives, as in the setup wizard, it is wanted.
 */
fun usbDebuggingWanted(bundle: PolicyBundle?): Boolean =
    bundle == null || mergePolicy(bundle.shared, bundle.user).restrictions.allowUsbDebugging

object UsbDebugging {
    fun isOn(context: Context): Boolean = Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1

    /**
     * Switches USB debugging on when it is off. Android still asks on the tablet's screen the first time a Dock connects,
     * and that tap cannot be skipped. Returns null when it is on (or now switched on), else why it could not be.
     * Tries the Guard's own WRITE_SECURE_SETTINGS first (see [GuardSync.grantOwnPermissions]), then the Device Owner's
     * right to change this global setting.
     */
    fun keepOn(context: Context): String? {
        if (isOn(context)) return null
        val owner = DeviceOwner(context)
        if (!owner.isOwner) return "not the Device Owner"
        val direct = try {
            Settings.Global.putInt(context.contentResolver, Settings.Global.ADB_ENABLED, 1)
            null
        } catch (e: SecurityException) {
            "Android refused: ${e.message}"
        }
        if (direct == null && isOn(context)) return null
        val viaOwner = try {
            owner.dpm.setGlobalSetting(owner.admin, Settings.Global.ADB_ENABLED, "1")
            if (isOn(context)) null else "the setting did not stick"
        } catch (e: SecurityException) {
            "Android refused: ${e.message}"
        }
        if (viaOwner != null) Log.w(TAG, "USB debugging not switched on: $viaOwner (direct write: $direct)")
        return viaOwner
    }
}
