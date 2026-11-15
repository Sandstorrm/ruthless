package me.sandstorm.ruthless.admin.net

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the app knows about the Server it signed in to. `token` is the admin session token (a Bearer token). */
data class SessionState(val serverUrl: String, val token: String?) {
    val signedIn get() = token != null && serverUrl.isNotEmpty()
}

/** The Server URL and admin token, kept in the app's private storage. */
class Session(context: Context) {
    private val prefs = context.getSharedPreferences("admin_session", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(SessionState(prefs.getString("server", "") ?: "", prefs.getString("token", null)))
    val state: StateFlow<SessionState> = _state

    val serverUrl get() = _state.value.serverUrl
    val token get() = _state.value.token

    fun signIn(serverUrl: String, token: String) {
        prefs.edit().putString("server", serverUrl).putString("token", token).apply()
        _state.value = SessionState(serverUrl, token)
    }

    /** Forgets the token but keeps the Server URL, so the sign-in screen is prefilled. */
    fun signOut() {
        prefs.edit().remove("token").apply()
        _state.value = SessionState(_state.value.serverUrl, null)
    }

    companion object {
        /** `10.0.0.5:3010`, `http://host/` and `https://host` all become a base URL with no trailing slash. */
        fun normalizeUrl(input: String): String {
            val t = input.trim().trimEnd('/')
            if (t.isEmpty()) return ""
            return if (t.startsWith("http://") || t.startsWith("https://")) t else "http://$t"
        }
    }
}
