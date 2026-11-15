package me.sandstorm.ruthless.admin

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.sandstorm.ruthless.admin.alerts.AlertIntents
import me.sandstorm.ruthless.admin.net.Session
import me.sandstorm.ruthless.admin.settings.rememberThemeMode
import me.sandstorm.ruthless.admin.ui.AdminTheme
import me.sandstorm.ruthless.admin.ui.LocalAdmin

class MainActivity : ComponentActivity() {
    /** The page a tapped notification asks for, until the root has gone there. */
    private var launchRoute by mutableStateOf<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AdminApp
        // Debug builds only: `adb shell am start -n .../.MainActivity --es server HOST:PORT --es token TOKEN` signs in without typing a password.
        if (BuildConfig.DEBUG) {
            val server = intent.getStringExtra("server")
            val token = intent.getStringExtra("token")
            if (server != null && token != null) app.session.signIn(Session.normalizeUrl(server), token)
        }
        readRoute(intent)
        setContent {
            CompositionLocalProvider(LocalAdmin provides app) {
                AdminTheme(rememberThemeMode()) { AdminRoot(launchRoute) { launchRoute = null } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readRoute(intent)
    }

    private fun readRoute(intent: Intent) {
        AlertIntents.routeOf(intent.getStringExtra(AlertIntents.EXTRA_ROUTE), intent.getStringExtra(AlertIntents.EXTRA_USER_ID))?.let { launchRoute = it }
    }
}
