package me.sandstorm.ruthless.admin.ui

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** The modules of one QR code (true is dark), without a quiet zone. [size] modules each way. */
class QrModules(val size: Int, private val dark: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = x in 0 until size && y in 0 until size && dark[y * size + x]
}

/**
 * Encodes [text] with ZXing. [plain] is the lowest error correction (L), for the long, dense setup wizard code; a normal
 * code uses M, as the panel's does. Text that is not plain ASCII is written as UTF-8.
 */
fun encodeQr(text: String, plain: Boolean = false): QrModules {
    val level = if (plain) ErrorCorrectionLevel.L else ErrorCorrectionLevel.M
    val hints = if (text.all { it.code < 128 }) emptyMap() else mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = Encoder.encode(text, level, hints).matrix
    val size = matrix.width
    val dark = BooleanArray(size * size) { matrix.get(it % size, it / size).toInt() == 1 }
    return QrModules(size, dark)
}
