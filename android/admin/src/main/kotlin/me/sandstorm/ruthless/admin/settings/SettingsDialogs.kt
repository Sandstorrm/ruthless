package me.sandstorm.ruthless.admin.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import java.io.IOException
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.TimeZone
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.DockText

/** A filled, soft text field with the settings sheets' common behavior: typing clears the sheet's error. */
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
    val scheme = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = { onChange(it); clearError() },
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supporting?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
        shape = RoundedCornerShape(20.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceContainerHighest,
            unfocusedContainerColor = scheme.surfaceContainerHighest,
            errorContainerColor = scheme.errorContainer.copy(alpha = 0.5f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** The explanation at the top of a sheet. */
@Composable
private fun Lead(text: String, beforeLink: () -> Unit = {}) {
    DockText(text, MaterialTheme.typography.bodyLarge, MaterialTheme.colorScheme.onSurfaceVariant, before = beforeLink)
}

/** A quiet note under a field. */
@Composable
private fun Note(text: String, error: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ServerUrlDialog(saved: List<String>, appUrl: String, onDismiss: () -> Unit, onClear: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    // What the Check button said about each row, by position. A reorder or removal drops them all, an edit drops the row's;
    // `generation` makes an answer that arrives after that get ignored.
    var results by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var checking by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var generation by remember { mutableIntStateOf(0) }
    // Until one is saved, the list offers the address the app is connected to, as the panel offers the one its page is open on.
    var entries by remember { mutableStateOf(saved.ifEmpty { listOfNotNull(ServerUrlRules.parse(appUrl)) }.ifEmpty { listOf("") }) }
    val checked = ServerUrlList.check(entries)
    val urls = (checked as? ServerUrlList.Checked.Ok)?.urls.orEmpty()
    val loopback = urls.any { ServerUrlRules.isLoopback(it) }
    EntrySheet(
        title = if (entries.size > 1) "Server URLs" else "Server URL",
        icon = Icons.Filled.Dns,
        confirmEnabled = checked is ServerUrlList.Checked.Bad || (urls.isNotEmpty() && urls != saved),
        onDismiss = onDismiss,
        onClear = if (saved.isNotEmpty()) onClear else null,
        onConfirm = {
            when (checked) {
                is ServerUrlList.Checked.Bad -> checked.message
                is ServerUrlList.Checked.Ok ->
                    if (checked.urls.isEmpty()) "Enter at least one full address, like http://192.168.1.10:3010."
                    else attempt("Could not save.", { if (it == "invalid_server_url") "One of the addresses is not a full address, like http://192.168.1.10:3010." else null }) { client.saveServerUrls(checked.urls) }
                        .also { if (it == null) onSaved("Server URLs saved.") }
            }
        },
    ) { _, clearError ->
        Lead("How devices reach this Server. Pairing QR codes carry the first address, and devices try the others in order when it does not answer. Use addresses devices can open, not localhost.")
        entries.forEachIndexed { i, entry ->
            Field(
                entry, { v -> entries = entries.toMutableList().also { it[i] = v }; results = results - i }, ServerUrlList.label(i, entries.size), clearError,
                keyboardType = KeyboardType.Uri, isError = entry.isNotBlank() && ServerUrlRules.parse(entry) == null,
            )
            val address = ServerUrlRules.parse(entry)
            ExTonalButton(
                enabled = address != null && i !in checking, modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val asked = generation
                    checking = checking + i
                    results = results - i
                    scope.launch {
                        val text = try {
                            serverCheckText(client.checkServerUrl(address!!))
                        } catch (e: IOException) {
                            if (e.apiError == "invalid_server_url") "That is not a full address, like http://192.168.1.10:3010." else "Could not check it: ${e.message ?: "no answer from the Server"}"
                        }
                        checking = checking - i
                        if (asked == generation && entries.getOrNull(i) == entry) results = results + (i to text)
                    }
                },
            ) { Text(if (i in checking) "Checking" else "Check") }
            results[i]?.let { Note(it) }
            if (entries.size > 1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExTonalButton(onClick = { entries = ServerUrlList.move(entries, i, -1); results = emptyMap(); generation++; clearError() }, enabled = i > 0, modifier = Modifier.weight(1f)) { Text("Move up") }
                    ExTonalButton(onClick = { entries = ServerUrlList.move(entries, i, 1); results = emptyMap(); generation++; clearError() }, enabled = i < entries.size - 1, modifier = Modifier.weight(1f)) { Text("Move down") }
                    ExTonalButton(onClick = { entries = ServerUrlList.remove(entries, i).ifEmpty { listOf("") }; results = emptyMap(); generation++; clearError() }, modifier = Modifier.weight(1f)) { Text("Remove") }
                }
            }
        }
        ExTonalButton(onClick = { entries = entries + ""; clearError() }, modifier = Modifier.fillMaxWidth()) { Text("Add address") }
        if (saved.isEmpty()) Note("Not saved yet. The first address is the one this app uses to reach the Server; save it to turn on pairing QR codes.")
        if (loopback) Note("A loopback address only works on this machine. Devices can't reach it.", error = true)
    }
}

@Composable
fun TimeZoneDialog(saved: String, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    var value by remember { mutableStateOf(saved) }
    val phone = TimeZone.getDefault().id
    EntrySheet(
        title = "Time zone",
        icon = Icons.Filled.Schedule,
        confirmEnabled = value.trim().isNotEmpty() && value.trim() != saved,
        onDismiss = onDismiss,
        onConfirm = {
            attempt("Could not save.", { if (it == "invalid_time_zone") "That is not a time zone name. Use one like Europe/London." else null }) { client.saveTimeZone(value.trim()) }
                .also { if (it == null) onSaved("Time zone saved.") }
        },
    ) { _, clearError ->
        Lead("Docking deadlines and the nightly token rotation are times of day. The Server runs in its own zone, so tell it yours. It should match the devices' zone.")
        Field(value, { value = it }, "Time zone", clearError)
        if (phone != value.trim()) {
            ExTonalButton(onClick = { value = phone; clearError() }, modifier = Modifier.fillMaxWidth()) { Text("Use this phone's ($phone)", textAlign = TextAlign.Center) }
        }
    }
}

@Composable
fun HeartbeatDialog(savedMs: Long, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    val start = Heartbeat.split(savedMs)
    var amount by remember { mutableStateOf(start.amount.toString()) }
    var unit by remember { mutableStateOf(start.unit) }
    val ms = Heartbeat.toMs(amount, unit)
    val default = Heartbeat.split(Heartbeat.DEFAULT_MS)
    EntrySheet(
        title = "Heartbeat",
        icon = Icons.Filled.MonitorHeart,
        confirmEnabled = ms != null && ms != savedMs,
        onDismiss = onDismiss,
        onConfirm = {
            if (ms == null) "Pick a time from 1 second to 1 hour."
            else attempt("Could not save.") { client.saveHeartbeat(ms) }
                .also { if (it == null) onSaved("Heartbeat interval saved. Online devices pick it up now; offline ones at their next sync.") }
        },
    ) { _, clearError ->
        Lead("How often each Guard tells the Server it is alive, with its battery. It is not written to the logs. A short interval makes the Online status and battery fresher but sends more requests; a device counts as offline after 2.5 intervals without one (never less than 11 minutes).")
        Field(amount, { amount = it }, "Every", clearError, keyboardType = KeyboardType.Decimal, isError = ms == null && amount.isNotEmpty())
        Choice(Heartbeat.IntervalUnit.entries, unit, { it.label }, { unit = it; clearError() })
        ExTonalButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = !(unit == default.unit && amount == default.amount.toString()),
            onClick = {
                amount = default.amount.toString()
                unit = default.unit
                clearError()
            },
        ) { Text("Reset to 5 minutes") }
    }
}

@Composable
fun QuickSignInDialog(saved: QuickSignInDto, onDismiss: () -> Unit, onClear: () -> Unit, onSaved: (String) -> Unit) {
    val client = rememberClient()
    var email by remember { mutableStateOf(saved.email ?: "") }
    var password by remember { mutableStateOf("") }
    EntrySheet(
        title = "Quick sign in",
        icon = Icons.Filled.Key,
        confirmEnabled = QuickSignInRules.changed(saved.email, email, password),
        onDismiss = onDismiss,
        onClear = if (saved.email != null || saved.passwordSet) onClear else null,
        onConfirm = {
            QuickSignInRules.problem(email, password)
                ?: attempt("Could not save.", { QuickSignInRules.message(it) }) { client.saveQuick(QuickSignInRules.body(saved.email, email, password)) }
                    .also { if (it == null) onSaved("Quick sign in saved.") }
        },
    ) { _, clearError ->
        Lead("One email and password for every device. With a device in a Dock, tap into the field on it, then open the device's Live menu and press Type email or Type password. The Dock types it over ADB, so it never touches the clipboard.", beforeLink = onDismiss)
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
    EntrySheet(
        title = "Setup Wi-Fi",
        icon = Icons.Filled.Wifi,
        confirmEnabled = WifiRules.changed(saved, ssid, security, hidden, password),
        onDismiss = onDismiss,
        onClear = if (has) onClear else null,
        onConfirm = {
            WifiRules.problem(ssid, security, password, saved.passwordSet)
                ?: attempt("Could not save.", { WifiRules.message(it) }) { client.saveWifi(WifiRules.body(saved, ssid, security, hidden, password)) }
                    .also { if (it == null) onSaved("Wi-Fi saved.") }
        },
    ) { _, clearError ->
        Lead("The network a factory reset device joins when you scan the Setup QR code in the pairing dialog, so it can download the Guard. Optional: without it the device asks for a network by hand. The password goes into the QR code, so only show that code to people you would give the password to.")
        Field(ssid, { ssid = it }, "Network name", clearError)
        Choice(WifiRules.Security.entries, security, { it.label }, { security = it; clearError() })
        Note("WPA covers WPA2 and WPA3. Open has no password.")
        if (security != WifiRules.Security.None) {
            Field(
                password, { password = it }, "Password", clearError, password = true,
                placeholder = if (saved.passwordSet) "•".repeat(10) else null,
                supporting = if (saved.passwordSet) "Saved and not shown again. Type a new one to change it." else "No password is saved.",
            )
        }
        ConnectedGroup {
            row { ToggleRow("Hidden network", "Turn on if the network does not broadcast its name.", hidden, onChange = { hidden = it; clearError() }) }
        }
    }
}
