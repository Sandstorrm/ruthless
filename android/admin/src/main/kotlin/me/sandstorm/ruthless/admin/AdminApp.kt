package me.sandstorm.ruthless.admin

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.net.AdminClient
import me.sandstorm.ruthless.admin.net.PanelEvents
import me.sandstorm.ruthless.admin.net.Session

/** Holds what every screen shares: the sign-in, the HTTP client and the panel's change stream. */
class AdminApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var session: Session
        private set
    lateinit var client: AdminClient
        private set
    lateinit var events: PanelEvents
        private set

    override fun onCreate() {
        super.onCreate()
        session = Session(this)
        client = AdminClient(session)
        events = PanelEvents(session)
        me.sandstorm.ruthless.admin.alerts.AlertController.install(this)
        // The change stream runs while signed in.
        scope.launch { session.state.collectLatest { if (it.signedIn) events.run() } }
    }
}
