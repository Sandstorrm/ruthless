package me.sandstorm.ruthless.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import me.sandstorm.ruthless.core.policy.mergePolicy
import me.sandstorm.ruthless.core.rules.VolumeCaps

private const val TAG = "GuardVolume"
private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
/** Clamps closer together than this are logged as one entry that says how many there were, so a held volume button does not flood the log. */
private const val LOG_EVERY_MS = 30_000L

/** Outputs that count as headphones for the separate cap. Android cannot tell a Bluetooth speaker from Bluetooth headphones, so both count. */
private val HEADPHONE_TYPES = setOf(
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID,
)

/**
 * Keeps the media volume at or under the cap from the policy's `volume_cap` rule, with a separate cap while the sound goes
 * to headphones. The decisions are in core ([VolumeCaps]); this reads and sets the volume. Android keeps one volume per
 * output, so a change of output is checked too.
 */
class VolumeEnforcer(private val context: Context, private val store: GuardStore = GuardStore(context)) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    private var callback: AudioDeviceCallback? = null
    private var lastLoggedAt = 0L
    private var suppressed = 0

    /** Whether the media sound is going to headphones now. */
    fun headphonesActive(): Boolean {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        return audio.getAudioDevicesForAttributes(media).any { it.type in HEADPHONE_TYPES }
    }

    /** Lowers the media volume to the cap when it is over. Safe to call at any time; does nothing without a policy or a cap. */
    @Synchronized fun enforce() {
        try {
            val bundle = store.loadBundle() ?: return
            val cap = VolumeCaps.resolve(mergePolicy(bundle.shared, bundle.user).rules) ?: return
            val headphones = headphonesActive()
            val percent = VolumeCaps.percentFor(cap, headphones)
            val min = audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val limit = VolumeCaps.maxIndex(percent, min, max)
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (current <= limit) return
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, limit, 0)
            logClamp(current, limit, min, max, percent, headphones)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not enforce the volume cap", e)
        }
    }

    private fun logClamp(from: Int, to: Int, min: Int, max: Int, capPercent: Int, headphones: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (lastLoggedAt != 0L && now - lastLoggedAt < LOG_EVERY_MS) {
            suppressed++
            return
        }
        val range = (max - min).coerceAtLeast(1)
        EventLog.record(
            context, "volume_clamped",
            "fromPercent" to (from - min) * 100 / range, "toPercent" to (to - min) * 100 / range, "capPercent" to capPercent,
            "headphones" to headphones, "more" to suppressed,
        )
        lastLoggedAt = now
        suppressed = 0
    }

    /** Starts watching: a volume change and a change of output are each checked at once. Call from the service, once. */
    fun start() {
        if (receiver != null) return
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = enforce()
        }.also { context.registerReceiver(it, IntentFilter(VOLUME_CHANGED), Context.RECEIVER_EXPORTED) }
        callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = enforce()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = enforce()
        }.also { audio.registerAudioDeviceCallback(it, handler) }
    }

    fun stop() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
        callback?.let { audio.unregisterAudioDeviceCallback(it) }
        callback = null
    }
}
