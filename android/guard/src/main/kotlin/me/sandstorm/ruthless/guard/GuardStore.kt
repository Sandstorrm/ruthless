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
}
