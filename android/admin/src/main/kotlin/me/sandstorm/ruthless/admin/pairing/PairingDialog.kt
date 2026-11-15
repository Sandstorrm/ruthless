package me.sandstorm.ruthless.admin.pairing

import androidx.compose.runtime.Composable

/**
 * Contract for the Home and User screens: the pairing dialog for [userId] (makes a pairing token, shows it with the
 * Pair and Guard app QR codes, closes when the device pairs). The Devices work replaces this stub; keep this signature.
 * [onPaired] runs when the new device appears so the caller reloads.
 */
@Composable
fun PairingDialog(userId: String, userName: String, onDismiss: () -> Unit, onPaired: () -> Unit) {
    onDismiss()
}
