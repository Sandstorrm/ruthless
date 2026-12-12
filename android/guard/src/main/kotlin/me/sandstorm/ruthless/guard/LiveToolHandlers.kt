package me.sandstorm.ruthless.guard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import me.sandstorm.ruthless.core.command.CommandResult
import me.sandstorm.ruthless.core.command.LiveTools
import me.sandstorm.ruthless.core.model.Command

/**
 * The live tools (spec: Features > Live tools): `screenshot`, `current_app` and `find_it`. Each runs when the command
 * arrives and answers at once; the Server does not queue them for a tablet that is offline.
 */
class LiveToolHandlers(private val context: Context, private val store: GuardStore) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)

    /** `screenshot`: takes one through the accessibility service and uploads it. Blocking. */
    fun screenshot(command: Command): CommandResult {
        val pairing = store.pairing ?: return CommandResult.failed("Not paired")
        if (!context.getSystemService(PowerManager::class.java).isInteractive) return CommandResult.failed("The screen is off")
        val refused = ScreenshotService.enable(context) // Cheap when it is already on; covers a service that was switched off.
        val service = waitForService() ?: return CommandResult.failed(
            if (refused != null) "Screenshots are not set up on this device. The Dock turns them on when it sets the device up or while it is docked overnight. ($refused)"
            else "The screenshot service is not running yet. Try again in a moment.",
        )
        val jpeg = try {
            service.capture()
        } catch (e: IllegalStateException) {
            return CommandResult.failed(e.message)
        }
        val servers = GuardServers.of(context) ?: return CommandResult.failed("Not paired")
        servers.call(pairing.deviceToken) { it.uploadScreenshot(command.id, jpeg) }
        return CommandResult.done("${jpeg.size / 1024} KB")
    }

    /** The service starts a moment after it is switched on. */
    private fun waitForService(): ScreenshotService? {
        val until = System.currentTimeMillis() + 3_000
        while (ScreenshotService.instance == null && System.currentTimeMillis() < until) Thread.sleep(100)
        return ScreenshotService.instance
    }

    /** `current_app`: the app in front, read from usage events, or none on the home screen or with the screen off. */
    fun currentApp(@Suppress("UNUSED_PARAMETER") command: Command): CommandResult {
        val screenOn = context.getSystemService(PowerManager::class.java).isInteractive
        val pkg = if (screenOn) foregroundPackage() else null
        val label = pkg?.let {
            try {
                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(it, 0)).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }
        return CommandResult.done(LiveTools.currentAppDetail(pkg, label, screenOn))
    }

    private fun foregroundPackage(): String? {
        val now = System.currentTimeMillis()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(now - LOOKBACK_MS, now)
        val list = ArrayList<Pair<String, Boolean>>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> list += e.packageName to true
                UsageEvents.Event.ACTIVITY_PAUSED -> list += e.packageName to false
            }
        }
        val pkg = LiveTools.foreground(list) ?: return null
        val home = context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return pkg.takeIf { it != home } // The launcher means the home screen.
    }

    private var player: MediaPlayer? = null
    private var savedVolume: Int? = null
    private val stopPlaying = Runnable { stopFindIt() }

    /** `find_it`: plays the alarm sound on the alarm stream at full volume, which silent mode does not mute. `seconds: 0` stops it. */
    fun findIt(command: Command): CommandResult {
        val seconds = LiveTools.findItSeconds(command.params) ?: return CommandResult.rejected("find_it needs seconds from 0 to ${LiveTools.MAX_FIND_IT_SECONDS}")
        main.post { stopFindIt() }
        if (seconds == 0) return CommandResult.done("Stopped")
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: return CommandResult.failed("This device has no alarm sound")
        main.post {
            try {
                savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
                player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    setDataSource(context, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                main.postDelayed(stopPlaying, seconds * 1000L)
            } catch (e: Exception) {
                stopFindIt()
            }
        }
        return CommandResult.done("Playing for $seconds seconds")
    }

    private fun stopFindIt() {
        main.removeCallbacks(stopPlaying)
        player?.runCatching { stop(); release() }
        player = null
        savedVolume?.let { runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } }
        savedVolume = null
    }

    private companion object {
        const val LOOKBACK_MS = 6 * 60 * 60 * 1000L
    }
}
