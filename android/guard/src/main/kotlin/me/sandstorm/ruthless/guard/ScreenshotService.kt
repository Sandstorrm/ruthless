package me.sandstorm.ruthless.guard

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Device Owner cannot capture the screen silently, so screenshots go through an accessibility service (spec: Features >
 * Live tools). It declares no event types and reads nothing from the screen: it only exists to call `takeScreenshot`.
 */
class ScreenshotService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        onConnected?.invoke()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Takes the screenshot and returns it as a JPEG no wider than [MAX_EDGE] px, or throws with the reason. Blocking. */
    fun capture(): ByteArray {
        val result = arrayOfNulls<Bitmap>(1)
        var error: String? = null
        val done = CountDownLatch(1)
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(shot: ScreenshotResult) {
                try {
                    val hw = Bitmap.wrapHardwareBuffer(shot.hardwareBuffer, shot.colorSpace)
                    result[0] = hw?.copy(Bitmap.Config.ARGB_8888, false)
                    hw?.recycle()
                    if (result[0] == null) error = "The screenshot had no picture"
                } finally {
                    shot.hardwareBuffer.close()
                    done.countDown()
                }
            }

            override fun onFailure(errorCode: Int) {
                error = when (errorCode) {
                    ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Android allows one screenshot a second"
                    ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "The screen shows something Android does not let anyone capture"
                    ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "No display to capture"
                    ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "The accessibility service has no screenshot access"
                    else -> "Android could not take the screenshot (code $errorCode)"
                }
                done.countDown()
            }
        })
        if (!done.await(8, TimeUnit.SECONDS)) throw IllegalStateException("Android did not answer the screenshot request")
        error?.let { throw IllegalStateException(it) }
        val bmp = result[0]!!
        val scaled = if (maxOf(bmp.width, bmp.height) > MAX_EDGE) {
            val k = MAX_EDGE.toFloat() / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true).also { bmp.recycle() }
        } else bmp
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 70, it); scaled.recycle() }.toByteArray()
    }

    companion object {
        const val MAX_EDGE = 1600

        /** The running service, or null while it is off or not yet connected. */
        @Volatile var instance: ScreenshotService? = null
            private set

        /** Called when the service comes up, so the Guard can tell the server it can take screenshots now. */
        @Volatile var onConnected: (() -> Unit)? = null

        private fun component(context: Context) = ComponentName(context, ScreenshotService::class.java).flattenToString()

        /** Whether the setting that turns the service on lists it. The service may still be starting. */
        fun isEnabled(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.split(':')?.contains(component(context)) == true

        /**
         * Turns the service on without anyone going into Settings. Needs WRITE_SECURE_SETTINGS, which the Device Owner
         * grants to the Guard first. Returns null when it is on (or now switched on), else why it could not be.
         */
        fun enable(context: Context): String? {
            if (isEnabled(context)) return null
            return try {
                val cr = context.contentResolver
                val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                val next = (list.split(':').filter { it.isNotBlank() } + component(context)).joinToString(":")
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                null
            } catch (e: SecurityException) {
                "Android refused: ${e.message}"
            }
        }
    }
}
