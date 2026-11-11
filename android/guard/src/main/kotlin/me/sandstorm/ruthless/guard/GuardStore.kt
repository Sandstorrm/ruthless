package me.sandstorm.ruthless.guard

import android.content.Context
import android.content.SharedPreferences
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.PolicyBundle

data class Pairing(val serverUrl: String, val deviceId: String, val userId: String, val deviceToken: String)

/**
 * Everything the Guard keeps between runs. Lives in device-protected storage so enforcement works
 * from boot, before the tablet is first unlocked.
 */
class GuardStore(context: Context) {
    private val prefs: SharedPreferences =
        (if (context.isDeviceProtectedStorage) context else context.createDeviceProtectedStorageContext())
            .getSharedPreferences("guard", Context.MODE_PRIVATE)

    var pairing: Pairing?
        get() {
            val url = prefs.getString("server_url", null) ?: return null
            val token = prefs.getString("device_token", null) ?: return null
            return Pairing(url, prefs.getString("device_id", "") ?: "", prefs.getString("user_id", "") ?: "", token)
        }
        set(value) {
            prefs.edit().apply {
                if (value == null) {
                    remove("server_url"); remove("device_id"); remove("user_id"); remove("device_token")
                } else {
                    putString("server_url", value.serverUrl); putString("device_id", value.deviceId)
                    putString("user_id", value.userId); putString("device_token", value.deviceToken)
                }
            }.apply()
        }

    /** The last policy bundle the server sent. This is what the Guard enforces while offline. */
    fun loadBundle(): PolicyBundle? =
        prefs.getString("bundle", null)?.let { runCatching { GuardJson.decodeFromString<PolicyBundle>(it) }.getOrNull() }

    fun saveBundle(rawJson: String) {
        prefs.edit().putString("bundle", rawJson).apply()
    }

    /** Packages the Enforcer has hidden or suspended, so it can undo them when the policy no longer blocks them. */
    var touchedPackages: Set<String>
        get() = prefs.getStringSet("touched", emptySet()) ?: emptySet()
        set(value) { prefs.edit().putStringSet("touched", value).apply() }

    /** Hash of the app list last sent to the server, so it is only sent again when it changes. */
    var reportedAppsHash: Int
        get() = prefs.getInt("reported_apps_hash", 0)
        set(v) { prefs.edit().putInt("reported_apps_hash", v).apply() }

    // Bookkeeping for the event collectors (EventCollectors.kt). -1 means "not recorded yet".

    var lastBootCount: Int
        get() = prefs.getInt("last_boot_count", -1)
        set(v) { prefs.edit().putInt("last_boot_count", v).apply() }

    /** `elapsedRealtime` at the last heartbeat. Compared only within one boot. */
    var lastHeartbeatElapsed: Long
        get() = prefs.getLong("last_heartbeat_elapsed", -1)
        set(v) { prefs.edit().putLong("last_heartbeat_elapsed", v).apply() }

    var lastUserCount: Int
        get() = prefs.getInt("last_user_count", -1)
        set(v) { prefs.edit().putInt("last_user_count", v).apply() }

    /** Wall clock minus `elapsedRealtime` at the last check, and the boot it was taken in. A jump means the clock was set. */
    var clockOffset: Long
        get() = prefs.getLong("clock_offset", Long.MIN_VALUE)
        set(v) { prefs.edit().putLong("clock_offset", v).apply() }

    var clockOffsetBoot: Int
        get() = prefs.getInt("clock_offset_boot", -1)
        set(v) { prefs.edit().putInt("clock_offset_boot", v).apply() }

    /** Where the usage poll left off, epoch ms. */
    var usageCursor: Long
        get() = prefs.getLong("usage_cursor", -1)
        set(v) { prefs.edit().putLong("usage_cursor", v).apply() }

    var openUsage: OpenSession?
        get() {
            val pkg = prefs.getString("open_usage_pkg", null) ?: return null
            val paused = prefs.getLong("open_usage_paused", -1)
            return OpenSession(pkg, prefs.getLong("open_usage_start", 0), paused.takeIf { it >= 0 })
        }
        set(v) {
            prefs.edit().apply {
                if (v == null) {
                    remove("open_usage_pkg"); remove("open_usage_start"); remove("open_usage_paused")
                } else {
                    putString("open_usage_pkg", v.pkg); putLong("open_usage_start", v.start); putLong("open_usage_paused", v.pausedAt ?: -1)
                }
            }.apply()
        }
}
