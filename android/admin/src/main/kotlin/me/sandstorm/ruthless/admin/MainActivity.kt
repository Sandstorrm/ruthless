package me.sandstorm.ruthless.admin

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import me.sandstorm.ruthless.admin.settings.ThemeChoice
import me.sandstorm.ruthless.admin.ui.MotionOverride
import me.sandstorm.ruthless.admin.ui.ThemeMode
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
        // Debug builds only, for looking at screens without changing the phone's own settings:
        // --es theme light|dark|system, --ef uiscale 0.55 (everything smaller, so a phone shows the tablet layout),
        // --ef fontscale 1.3, --ez still true (freeze the turning shapes). The screen also stays on while the app shows.
        var uiScale = 1f
        var fontScale = 1f
        if (BuildConfig.DEBUG) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            intent.getStringExtra("theme")?.let { name -> ThemeMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { ThemeChoice.set(this, it) } }
            uiScale = intent.getFloatExtra("uiscale", 1f).coerceIn(0.3f, 2f)
            fontScale = intent.getFloatExtra("fontscale", 1f).coerceIn(0.8f, 2f)
            MotionOverride.still = intent.getBooleanExtra("still", false)
        }
        readRoute(intent)
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalAdmin provides app, LocalDensity provides Density(density.density * uiScale, density.fontScale * fontScale)) {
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
