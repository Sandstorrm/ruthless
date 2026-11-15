package me.sandstorm.ruthless.admin.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.util.TimeZone
import me.sandstorm.ruthless.admin.ui.rememberClient

/** A text field with the settings dialogs' common behavior: typing clears the dialog's error. */
@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    clearError: () -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    placeholder: String? = null,
    supporting: String? = null,
    isError: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it); clearError() },
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supporting?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
        modifier = modifier.fillMaxWidth(),
    )
}

/** A switch with a label, for forms: it only changes the form, nothing is saved until the dialog's button. */
@Composable
private fun FormSwitch(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RowText(label, hint, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun ServerUrlDialog(saved: String?, appUrl: String, onDismiss: () -> Unit, onClear: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    // Until one is saved, the field offers the address the app is connected to, as the panel offers the one its page is open on.
    var value by remember { mutableStateOf(saved ?: appUrl) }
    val clean = ServerUrlRules.parse(value)
    val loopback = clean != null && ServerUrlRules.isLoopback(clean)
    EntryDialog(
        title = "Server URL",
        confirmEnabled = value.trim().isNotEmpty() && value.trim() != (saved ?: ""),
        onDismiss = onDismiss,
        onClear = if (saved != null) onClear else null,
        onConfirm = {
            if (clean == null) "Enter a full address, like http://192.168.1.10:3010."
            else attempt("Could not save.", { if (it == "invalid_server_url") "Enter a full address, like http://192.168.1.10:3010." else null }) { client.saveServerUrl(clean) }
                .also { if (it == null) onSaved("Server URL saved.") }
        },
    ) { _, clearError ->
        Text("How tablets reach this Server. Pairing QR codes carry it, so use an address tablets can open, not localhost.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(value, { value = it }, "Server URL", clearError, keyboardType = KeyboardType.Uri)
        if (saved == null) Text("Not saved yet. This is the address this app uses to reach the Server; save it to turn on pairing QR codes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loopback) Text("That address only works on this machine. Tablets can't reach it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun TimeZoneDialog(saved: String, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    var value by remember { mutableStateOf(saved) }
    val phone = TimeZone.getDefault().id
    EntryDialog(
        title = "Time zone",
        confirmEnabled = value.trim().isNotEmpty() && value.trim() != saved,
        onDismiss = onDismiss,
        onConfirm = {
            attempt("Could not save.", { if (it == "invalid_time_zone") "That is not a time zone name. Use one like Europe/London." else null }) { client.saveTimeZone(value.trim()) }
                .also { if (it == null) onSaved("Time zone saved.") }
        },
    ) { _, clearError ->
        Text("Docking deadlines and the nightly token rotation are times of day. The Server runs in its own zone, so tell it yours. It should match the tablets' zone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(value, { value = it }, "Time zone", clearError)
        if (phone != value.trim()) TextButton(onClick = { value = phone; clearError() }) { Text("Use this phone's ($phone)") }
    }
}

@Composable
fun HeartbeatDialog(savedMs: Long, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    val start = Heartbeat.split(savedMs)
    var amount by remember { mutableStateOf(start.amount.toString()) }
    var unit by remember { mutableStateOf(start.unit) }
    val ms = Heartbeat.toMs(amount, unit)
    EntryDialog(
        title = "Heartbeat",
        confirmEnabled = ms != null && ms != savedMs,
        onDismiss = onDismiss,
        onConfirm = {
            if (ms == null) "Pick a time from 1 second to 1 hour."
            else attempt("Could not save.") { client.saveHeartbeat(ms) }
                .also { if (it == null) onSaved("Heartbeat interval saved. Online devices pick it up now; offline ones at their next sync.") }
        },
    ) { _, clearError ->
        Text(
            "How often each Guard tells the Server it is alive, with its battery. It is not written to the logs. A short interval makes the Online status and battery fresher but sends more requests; a device counts as offline after 2.5 intervals without one (never less than 11 minutes).",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Field(amount, { amount = it }, "Every", clearError, keyboardType = KeyboardType.Decimal, isError = ms == null && amount.isNotEmpty())
        Choice(Heartbeat.IntervalUnit.entries, unit, { it.label }, { unit = it; clearError() })
        TextButton(enabled = !(unit == Heartbeat.split(Heartbeat.DEFAULT_MS).unit && amount == Heartbeat.split(Heartbeat.DEFAULT_MS).amount.toString()), onClick = {
            val d = Heartbeat.split(Heartbeat.DEFAULT_MS)
            amount = d.amount.toString()
            unit = d.unit
            clearError()
        }) { Text("Reset to 5 minutes") }
    }
}

@Composable
fun QuickSignInDialog(saved: QuickSignInDto, onDismiss: () -> Unit, onClear: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    var email by remember { mutableStateOf(saved.email ?: "") }
    var password by remember { mutableStateOf("") }
    EntryDialog(
        title = "Quick sign in",
        confirmEnabled = QuickSignInRules.changed(saved.email, email, password),
        onDismiss = onDismiss,
        onClear = if (saved.email != null || saved.passwordSet) onClear else null,
        onConfirm = {
            QuickSignInRules.problem(email, password)
                ?: attempt("Could not save.", { QuickSignInRules.message(it) }) { client.saveQuick(QuickSignInRules.body(saved.email, email, password)) }
                    .also { if (it == null) onSaved("Quick sign in saved.") }
        },
    ) { _, clearError ->
        Text("One email and password for every device. With a tablet in a Dock, tap into the field on it, then open the device's Live menu and press Type email or Type password. The Dock types it over ADB, so it never touches the clipboard.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(email, { email = it }, "Email", clearError, keyboardType = KeyboardType.Email)
        Field(
            password, { password = it }, "Password", clearError, password = true,
            placeholder = if (saved.passwordSet) "•".repeat(10) else null,
            supporting = if (saved.passwordSet) "Saved and not shown again. Type a new one to change it." else "No password is saved.",
        )
    }
}

@Composable
fun WifiDialog(saved: WifiDto, onDismiss: () -> Unit, onClear: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    var ssid by remember { mutableStateOf(saved.ssid ?: "") }
    var security by remember { mutableStateOf(WifiRules.Security.of(saved.security)) }
    var hidden by remember { mutableStateOf(saved.hidden) }
    var password by remember { mutableStateOf("") }
    val has = saved.ssid != null
    EntryDialog(
        title = "Setup Wi-Fi",
        confirmEnabled = WifiRules.changed(saved, ssid, security, hidden, password),
        onDismiss = onDismiss,
        onClear = if (has) onClear else null,
        onConfirm = {
            WifiRules.problem(ssid, security, password, saved.passwordSet)
                ?: attempt("Could not save.", { WifiRules.message(it) }) { client.saveWifi(WifiRules.body(saved, ssid, security, hidden, password)) }
                    .also { if (it == null) onSaved("Wi-Fi saved.") }
        },
    ) { _, clearError ->
        Text(
            "The network a factory reset tablet joins when you scan the Setup QR code in the pairing dialog, so it can download the Guard. Optional: without it the tablet asks for a network by hand. The password goes into the QR code, so only show that code to people you would give the password to.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Field(ssid, { ssid = it }, "Network name", clearError)
        Choice(WifiRules.Security.entries, security, { it.label }, { security = it; clearError() })
        Text("WPA covers WPA2 and WPA3. Open has no password.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (security != WifiRules.Security.None) {
            Field(
                password, { password = it }, "Password", clearError, password = true,
                placeholder = if (saved.passwordSet) "•".repeat(10) else null,
                supporting = if (saved.passwordSet) "Saved and not shown again. Type a new one to change it." else "No password is saved.",
            )
        }
        FormSwitch("Hidden network", "Turn on if the network does not broadcast its name.", hidden) { hidden = it; clearError() }
    }
}
