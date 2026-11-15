package me.sandstorm.ruthless.admin.alerts

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The alert settings, in the app's private SharedPreferences (`alert_settings`): the main switch, one switch per category,
 * the id of the last alert seen (where the stream resumes) and whether the notification permission was asked for. Alerts
 * are on until switched off. The switches are [StateFlow]s so the service and the card follow a change at once.
 */
class AlertSettings private constructor(private val prefs: SharedPreferences) {
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    private val _categories = MutableStateFlow(AlertCategory.entries.filter { prefs.getBoolean(categoryKey(it), true) }.toSet())

    /** The main switch: the service runs, and notifications are raised, only while it is on. */
    val enabled: StateFlow<Boolean> = _enabled

    /** The categories that raise a notification. */
    val categories: StateFlow<Set<AlertCategory>> = _categories

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    fun setCategory(category: AlertCategory, on: Boolean) {
        prefs.edit().putBoolean(categoryKey(category), on).apply()
        _categories.value = if (on) _categories.value + category else _categories.value - category
    }

    fun isCategoryOn(category: AlertCategory) = category in _categories.value

    /** The id of the newest alert seen, 0 before any. The stream resumes after it (`Last-Event-ID`). */
    var lastAlertId: Long
        get() = prefs.getLong(KEY_LAST_ID, 0)
        set(value) = prefs.edit().putLong(KEY_LAST_ID, value).apply()

    /** Set once the permission dialog has been shown, so the card can point to Android's settings when it was refused. */
    var askedForPermission: Boolean
        get() = prefs.getBoolean(KEY_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED, value).apply()

    companion object {
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LAST_ID = "last_alert_id"
        private const val KEY_ASKED = "asked_permission"
        private fun categoryKey(c: AlertCategory) = "category_${c.id}"

        @Volatile private var instance: AlertSettings? = null

        fun of(context: Context): AlertSettings = instance ?: synchronized(this) {
            instance ?: AlertSettings(context.applicationContext.getSharedPreferences("alert_settings", Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}

/** How the service stands with the Server, for the card. */
enum class AlertLink { Off, Connecting, Connected, Waiting }

data class AlertConnectionState(val link: AlertLink, val detail: String? = null)

/** The service's connection state, shared in the process. [AlertService] writes it; [NotificationsCard] reads it. */
object AlertConnection {
    private val _state = MutableStateFlow(AlertConnectionState(AlertLink.Off))
    val state: StateFlow<AlertConnectionState> = _state

    fun set(link: AlertLink, detail: String? = null) {
        _state.value = AlertConnectionState(link, detail)
    }

    /** A line for the card. */
    fun describe(state: AlertConnectionState): String = when (state.link) {
        AlertLink.Off -> "Not running"
        AlertLink.Connecting -> "Connecting to the Server"
        AlertLink.Connected -> "Connected, listening for alerts"
        AlertLink.Waiting -> "Cannot reach the Server, trying again" + (state.detail?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
    }
}
