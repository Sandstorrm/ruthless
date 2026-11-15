package me.sandstorm.ruthless.admin.alerts

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.AdminApp

/**
 * Decides when [AlertService] runs: while alerts are switched on, the user is signed in and Android lets the app show
 * notifications (without that the service would hold a connection for nothing). Called after boot and an update
 * ([AlertBootReceiver]), when the card's switch or the permission changes, and, through [install], whenever the sign-in changes.
 */
object AlertController {
    fun shouldRun(enabled: Boolean, signedIn: Boolean, canNotify: Boolean): Boolean = enabled && signedIn && canNotify

    /** Starts the service when it should run, and stops it when it should not. Never throws: a start the system refuses (the app is in the background) is tried again at the next call. */
    fun sync(context: Context) {
        val app = context.applicationContext as AdminApp
        val run = shouldRun(AlertSettings.of(app).enabled.value, app.session.state.value.signedIn, AlertNotifier.canNotify(app))
        val intent = Intent(app, AlertService::class.java)
        try {
            if (run) app.startForegroundService(intent) else app.stopService(intent)
        } catch (_: RuntimeException) {
            // ForegroundServiceStartNotAllowedException and the like.
        }
    }

    /** Keeps the service in step with the sign-in and the main switch for as long as the app lives. Call once from `AdminApp.onCreate`. */
    fun install(app: AdminApp) {
        val settings = AlertSettings.of(app)
        app.scope.launch { combine(app.session.state, settings.enabled) { s, e -> s.signedIn to e }.collect { sync(app) } }
    }
}
