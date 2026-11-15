package me.sandstorm.ruthless.admin.alerts

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Stub: the alerts work makes this a foreground service holding the connection to the Server. */
class AlertService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
