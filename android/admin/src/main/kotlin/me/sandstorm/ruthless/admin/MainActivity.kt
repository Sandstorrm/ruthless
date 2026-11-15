package me.sandstorm.ruthless.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import me.sandstorm.ruthless.admin.net.Session
import me.sandstorm.ruthless.admin.ui.AdminTheme
import me.sandstorm.ruthless.admin.ui.LocalAdmin

class MainActivity : ComponentActivity() {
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
        setContent {
            CompositionLocalProvider(LocalAdmin provides app) {
                AdminTheme(me.sandstorm.ruthless.admin.ui.Appearance.get(this)) { AdminRoot() }
            }
        }
    }
}
