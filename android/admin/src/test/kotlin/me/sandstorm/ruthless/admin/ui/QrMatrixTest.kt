package me.sandstorm.ruthless.admin.ui

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import me.sandstorm.ruthless.admin.pairing.guardApkUrl
import me.sandstorm.ruthless.admin.pairing.pairingPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrMatrixTest {
    /** Draws [code] dark on white with a 4 module quiet zone, as the composable does, and reads it back with ZXing's own decoder. */
    private fun decode(code: QrModules, scale: Int = 6): String {
        val quiet = 4
        val side = (code.size + 2 * quiet) * scale
        val pixels = IntArray(side * side) { i ->
            val x = i % side / scale - quiet
            val y = i / side / scale - quiet
            if (code[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        return QRCodeReader().decode(bitmap).text
    }

    @Test
    fun `pairing payload reads back`() {
        val text = pairingPayload("http://10.0.0.32:3100", "abc_DEF-123")
        assertEquals(text, decode(encodeQr(text)))
    }

    @Test
    fun `guard app link reads back`() {
        val text = guardApkUrl("https://ruthless.example.com")
        assertEquals(text, decode(encodeQr(text)))
    }

    @Test
    fun `a long setup wizard code reads back at the lowest error correction`() {
        val text = """{"android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME":"me.sandstorm.ruthless.guard/me.sandstorm.ruthless.guard.GuardAdminReceiver","android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION":"https://ruthless.example.com/v1/guard.apk","android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM":"Zm9vYmFyYmF6cXV4Zm9vYmFyYmF6cXV4Zm9vYmFyYmF6cXV4","android.app.extra.PROVISIONING_SKIP_ENCRYPTION":true,"android.app.extra.PROVISIONING_WIFI_SSID":"Home","android.app.extra.PROVISIONING_WIFI_PASSWORD":"p4ss"}"""
        val plain = encodeQr(text, plain = true)
        assertEquals(text, decode(plain))
        // The lowest correction level makes the denser data fit a smaller code than a higher level would.
        assertTrue(plain.size <= encodeQr(text, plain = false).size)
    }

    @Test
    fun `text that is not ASCII is read back as UTF-8`() {
        val text = "Wi-Fi: Küche ☕"
        assertEquals(text, decode(encodeQr(text)))
    }

    @Test
    fun `the three finder patterns are in the corners`() {
        val code = encodeQr("hello")
        val s = code.size
        for ((fx, fy) in listOf(0 to 0, s - 7 to 0, 0 to s - 7)) {
            // A 7 by 7 ring around an empty ring around a 3 by 3 block.
            for (i in 0 until 7) {
                assertTrue(code[fx + i, fy]); assertTrue(code[fx + i, fy + 6]); assertTrue(code[fx, fy + i]); assertTrue(code[fx + 6, fy + i])
            }
            assertTrue(!code[fx + 1, fy + 1] && !code[fx + 5, fy + 5])
            assertTrue(code[fx + 3, fy + 3])
        }
    }

    @Test
    fun `reads outside the code are light`() {
        val code = encodeQr("x")
        assertTrue(!code[-1, 0] && !code[0, code.size])
    }
}
