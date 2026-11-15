package me.sandstorm.ruthless.admin.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Contract: draws [text] as a QR code (like the panel's `qr-code.tsx`; [plain] is the square-module, lowest error
 * correction, drawn-larger mode used for the long setup wizard code). The Devices work replaces this stub (it adds the
 * ZXing encoder); keep this signature.
 */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, plain: Boolean = false) {
    Text("QR: $text", modifier)
}
