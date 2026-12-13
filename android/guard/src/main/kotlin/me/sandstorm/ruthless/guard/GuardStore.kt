package me.sandstorm.ruthless.guard

import android.content.Context
import android.content.SharedPreferences
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.api.cleanAddresses
import me.sandstorm.ruthless.core.command.AckLedger
import kotlinx.serialization.encodeToString
import me.sandstorm.ruthless.core.model.GrantState
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.model.TimersReply
import me.sandstorm.ruthless.core.rules.GrantWindow
import me.sandstorm.ruthless.core.rules.TrustedClock
import me.sandstorm.ruthless.core.rules.UsageState

/**
 * What the Guard knows about its pairing. [serverUrl] is the Server's primary address, and always the first of [serverUrls]
 * (the ordered list the Guard tries, see schema/IDENTITY.md). [serverKey] is the pinned public key of the Server; null for a
 * Guard paired before keys existed, which pins the key on its first successful contact.
 */
data class Pairing(
    val serverUrl: String,
    val deviceId: String,
    val userId: String,
    val deviceToken: String,
    val serverKey: String? = null,
    val serverUrls: List<String> = listOf(serverUrl),
) {
    /** The addresses to try: [serverUrls] cleaned, with [serverUrl] first. */
    val addresses: List<String> get() = cleanAddresses(listOf(serverUrl) + serverUrls)
}

/**
 * Everything the Guard keeps between runs. Lives in device-protected storage so enforcement works
 * from boot, before the tablet is first unlocked.
 */
class GuardStore(context: Context) {
    private val prefs: SharedPreferences =
        (if (context.isDeviceProtectedStorage) context else context.createDeviceProtectedStorageContext())
            .getSharedPreferences("guard", Context.MODE_PRIVATE)

    /** The command acks this Guard gave and whether each went out (see [AckLedger]). */
    val ackLedger = AckLedger({ prefs.getString("command_acks", null) }, { prefs.edit().putString("command_acks", it).apply() })

    /** The trusted clock's anchor (see [GuardClock]). */
    val trustedClock = TrustedClock({ prefs.getString("trusted_clock", null) }, { prefs.edit().putString("trusted_clock", it).apply() })

    /** Foreground time per app for the current counting day on this device, and how far it has been counted. */
    var usage: UsageState
        get() = prefs.getString("usage", null)?.let { runCatching { GuardJson.decodeFromString<UsageState>(it) }.getOrNull() } ?: UsageState()
        set(v) { prefs.edit().putString("usage", GuardJson.encodeToString(v)).apply() }

    /** Timed grants. Ended ones are dropped whenever the list is rewritten. */
    var grants: List<GrantState>
        get() = prefs.getString("grants", null)?.let { runCatching { GuardJson.decodeFromString<List<GrantState>>(it) }.getOrNull() } ?: emptyList()
        set(v) { prefs.edit().putString("grants", GuardJson.encodeToString(v)).apply() }

    /** When each timed grant ran, including ones that ended, until the usage inside it has been counted. */
    var grantWindows: List<GrantWindow>
        get() = prefs.getString("grant_windows", null)?.let { runCatching { GuardJson.decodeFromString<List<GrantWindow>>(it) }.getOrNull() } ?: emptyList()
        set(v) { prefs.edit().putString("grant_windows", GuardJson.encodeToString(v)).apply() }

    /** What the User's other devices last reported for a day. Only used while its `day` is the current one. */
    var othersUsage: TimersReply?
        get() = prefs.getString("others_usage", null)?.let { runCatching { GuardJson.decodeFromString<TimersReply>(it) }.getOrNull() }
        set(v) { prefs.edit().apply { if (v == null) remove("others_usage") else putString("others_usage", GuardJson.encodeToString(v)) }.apply() }

    /** The Server whose log chain lives in the original `events.db` (see [EventLog]). Set the first time a log is opened. */
    var legacyLogServer: String?
        get() = prefs.getString("log_server", null)
        set(v) { prefs.edit().apply { if (v == null) remove("log_server") else putString("log_server", v) }.apply() }

    var pairing: Pairing?
        get() {
            val url = prefs.getString("server_url", null) ?: return null
            val token = prefs.getString("device_token", null) ?: return null
            val urls = prefs.getString("server_urls", null)?.let { runCatching { GuardJson.decodeFromString<List<String>>(it) }.getOrNull() } ?: emptyList()
            // The primary is the first of the list; "server_url" alone is what an older Guard stored.
            val all = cleanAddresses(listOf(url) + urls)
            return Pairing(all.firstOrNull() ?: url, prefs.getString("device_id", "") ?: "", prefs.getString("user_id", "") ?: "", token, prefs.getString("server_key", null), all.ifEmpty { listOf(url) })
        }
        set(value) {
            prefs.edit().apply {
                if (value == null) {
                    remove("server_url"); remove("device_id"); remove("user_id"); remove("device_token"); remove("server_urls"); remove("server_key")
                } else {
                    val all = value.addresses
                    putString("server_url", all.firstOrNull() ?: value.serverUrl); putString("server_urls", GuardJson.encodeToString(all))
                    putString("device_id", value.deviceId)
                    putString("user_id", value.userId); putString("device_token", value.deviceToken)
                    if (value.serverKey == null) remove("server_key") else putString("server_key", value.serverKey)
                }
            }.apply()
        }

    /** The last policy bundle the server sent. This is what the Guard enforces while offline. */
    fun loadBundle(): PolicyBundle? {
        val raw = prefs.getString("bundle", null) ?: return null
        // The PIN screen asks every couple of seconds. Parsing the JSON each time cost a frame, so keep the last result.
        cached?.let { if (it.first == raw) return it.second }
        return runCatching { GuardJson.decodeFromString<PolicyBundle>(raw) }.getOrNull().also { cached = raw to it }
    }

    @Volatile private var cached: Pair<String, PolicyBundle?>? = null

    fun saveBundle(rawJson: String) {
        prefs.edit().putString("bundle", rawJson).apply()
    }

    /** Forgets the pairing, the policy and the hidden-app list, for removal. After this the Guard enforces nothing. */
    fun forgetEverything() {
        prefs.edit().remove("server_url").remove("server_urls").remove("server_key").remove("device_id").remove("user_id").remove("device_token").remove("bundle").remove("touched")
            .remove("usage").remove("grants").remove("grant_windows").remove("others_usage").remove("trusted_clock").remove("timeout_dismissed").apply()
    }

    /** The id of the timeout the PIN ended here. The bundle may still carry it until the Server hears. */
    var timeoutDismissed: String?
        get() = prefs.getString("timeout_dismissed", null)
        set(v) { prefs.edit().apply { if (v == null) remove("timeout_dismissed") else putString("timeout_dismissed", v) }.apply() }

    /** Packages the Enforcer has hidden or suspended, so it can undo them when the policy no longer blocks them. */
    var touchedPackages: Set<String>
        get() = prefs.getStringSet("touched", emptySet()) ?: emptySet()
        set(value) { prefs.edit().putStringSet("touched", value).apply() }

    /** Wrong-PIN count and lockout for the offline PIN panel. Stored here so a restart does not reset the tries. */
    var pinLock: PinLockState
        get() = PinLockState(
            prefs.getInt("pin_failures", 0), prefs.getLong("pin_lock_ms", 0), prefs.getLong("pin_lock_start", 0), prefs.getInt("pin_lock_boot", -1),
        )
        set(v) {
            prefs.edit().putInt("pin_failures", v.failures).putLong("pin_lock_ms", v.lockMs)
                .putLong("pin_lock_start", v.lockStart).putInt("pin_lock_boot", v.lockBoot).apply()
        }

    /** Which side of a wide screen the PIN pad sits on: 0 left, 1 center, 2 right. Remembered between visits. */
    var padPosition: Int
        get() = prefs.getInt("pad_position", 1)
        set(v) { prefs.edit().putInt("pad_position", v).apply() }

    /** `elapsedRealtime` when the PIN screen's "Block installs" override ends, and the boot it was granted in. 0 means none. */
    var installsOverrideUntil: Long
        get() = prefs.getLong("installs_override_until", 0)
        set(v) { prefs.edit().putLong("installs_override_until", v).apply() }

    var installsOverrideBoot: Int
        get() = prefs.getInt("installs_override_boot", -1)
        set(v) { prefs.edit().putInt("installs_override_boot", v).apply() }

    /** The version an `update_guard` install is heading for; 0 when none is under way. The new Guard clears it when it starts. */
    var updatingTo: Int
        get() = prefs.getInt("updating_to", 0)
        set(v) { prefs.edit().putInt("updating_to", v).apply(); if (v != 0) prefs.edit().putInt("updating_failed_to", v).apply() }

    /** The version the last `updatingTo` was for, kept after it is cleared so a failure can name it. */
    val updatingFailedTo: Int get() = prefs.getInt("updating_failed_to", 0)

    /** Whether the Guard counted the tablet as docked at the last enforcement, so a change is logged once. */
    var lastDocked: Boolean
        get() = prefs.getBoolean("last_docked", false)
        set(v) { prefs.edit().putBoolean("last_docked", v).apply() }

    /** Hash of the app list last sent to the server, so it is only sent again when it changes. */
    var reportedAppsHash: Int
        get() = prefs.getInt("reported_apps_hash", 0)
        set(v) { prefs.edit().putInt("reported_apps_hash", v).apply() }

    // Bookkeeping for the event collectors (EventCollectors.kt). -1 means "not recorded yet".

    var lastBootCount: Int
        get() = prefs.getInt("last_boot_count", -1)
        set(v) { prefs.edit().putInt("last_boot_count", v).apply() }

    /** `elapsedRealtime` at the last maintenance pass. Compared only within one boot. (The preference keeps its old name.) */
    var lastMaintenanceElapsed: Long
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
