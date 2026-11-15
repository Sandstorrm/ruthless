package me.sandstorm.ruthless.admin.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.BuildConfig
import me.sandstorm.ruthless.admin.alerts.NotificationsCard
import me.sandstorm.ruthless.admin.ui.ConfirmDialog
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoaderContent
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ScreenList
import me.sandstorm.ruthless.admin.ui.ThemeMode
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader

/** What a Clear button is about to forget, so one confirm dialog serves all of them. */
private enum class Clearing(val title: String, val text: String, val done: String, val failed: String) {
    ServerUrl("Clear the Server URL?", "Pairing QR codes and the Add a Dock command need it, so they stop working until you save one again.", "Server URL cleared.", "Could not clear."),
    QuickSignIn("Clear Quick sign in?", "Forgets the saved email and password. It stays switched on or off as it is.", "Quick sign in cleared.", "Could not clear it."),
    Wifi("Clear the Setup Wi-Fi?", "Forgets the network and its password. The Setup QR code then leaves the Wi-Fi to be joined by hand.", "Wi-Fi cleared.", "Could not clear it."),
}

private enum class Editing { ServerUrl, TimeZone, Heartbeat, QuickSignIn, Wifi }

/** Settings, mirroring the panel's page: Appearance, Notifications, Server, Devices, Docks and the session. */
@Composable
fun SettingsScreen(nav: AdminNav) {
    val app = LocalAdmin.current
    val client = rememberClient()
    val snack = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val settings = rememberLoader { loadSettings() }
    val docks = rememberLoader { loadDocks() }
    // The Docks list is kept fresh every few seconds, as the panel's is, since a Dock coming and going is not a change the Server announces.
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            docks.reload()
        }
    }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var clearing by remember { mutableStateOf<Clearing?>(null) }

    fun saved(message: String) {
        editing = null
        settings.reload()
        scope.launch { snack.showSnackbar(message) }
    }

    Screen(title = "Settings", subtitle = "Make the app yours, and sign out.") {
        LoaderContent(settings) { data ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                ScreenList(Modifier.widthIn(max = 720.dp)) {
                    // ---- Appearance: this app's own theme (the panel's palette is the wallpaper's here) ----
                    item { SectionHeading("Appearance") }
                    item {
                        ConnectedGroup {
                            row {
                                RowText("Theme", "Follow your device, or stay light or dark.")
                                Choice(ThemeMode.entries, ThemeChoice.current(context), { it.name }, { ThemeChoice.set(context, it) })
                            }
                        }
                    }

                    item { SectionHeading("Notifications") }
                    item { NotificationsCard() }

                    // ---- Server ----
                    item { SectionHeading("Server") }
                    item {
                        ConnectedGroup {
                            row(onClick = { editing = Editing.ServerUrl }) {
                                RowText(
                                    "Server URL",
                                    "How tablets reach this Server. Pairing QR codes carry it, so use an address tablets can open, not localhost.",
                                    value = data.serverUrl ?: "Not saved yet",
                                )
                            }
                            row(onClick = { editing = Editing.TimeZone }) {
                                RowText(
                                    "Time zone",
                                    "Docking deadlines and the nightly token rotation are times of day. The Server runs in its own zone, so tell it yours. It should match the tablets' zone.",
                                    value = data.timeZone,
                                )
                            }
                        }
                    }

                    // ---- Devices ----
                    item { SectionHeading("Devices") }
                    item {
                        ConnectedGroup {
                            row(onClick = { editing = Editing.Heartbeat }) {
                                RowText(
                                    "Heartbeat",
                                    "How often each Guard tells the Server it is alive, with its battery. A device counts as offline after 2.5 intervals without one (never less than 11 minutes).",
                                    value = Heartbeat.describe(data.heartbeatMs),
                                )
                            }
                            row {
                                SwitchRow(
                                    "Time used under a grant counts towards daily limits",
                                    "On: an app that is used while it has a timed grant also uses up its daily limit. Off: a grant is extra time outside the rules, and the limit does not see it. A grant runs for its full time from the moment it is given, whether or not the app is open.",
                                    checked = data.countGrants,
                                    onChange = { next ->
                                        val failure = attempt("Could not save.") { client.saveGrants(next) }
                                        settings.reload()
                                        scope.launch {
                                            snack.showSnackbar(
                                                when {
                                                    failure != null -> failure
                                                    next -> "Time used under a grant now counts towards daily limits."
                                                    else -> "Time used under a grant no longer counts towards daily limits."
                                                },
                                            )
                                        }
                                        failure == null
                                    },
                                )
                            }
                            row {
                                SwitchRow(
                                    "Quick sign in",
                                    "One email and password for every device, so you can sign a tablet in without typing on it. It can be a family account: one Google account shared by the tablets, for the Play Store.",
                                    checked = data.quick.enabled,
                                    onChange = { next ->
                                        val failure = attempt("Could not save.") { client.saveQuickEnabled(next) }
                                        settings.reload()
                                        scope.launch { snack.showSnackbar(failure ?: if (next) "Quick sign in is on." else "Quick sign in is off.") }
                                        failure == null
                                    },
                                )
                            }
                            if (data.quick.enabled) {
                                row(onClick = { editing = Editing.QuickSignIn }) {
                                    RowText("Email and password", quickSummary(data.quick), value = data.quick.email ?: "No email saved")
                                }
                            }
                            row(onClick = { editing = Editing.Wifi }) {
                                RowText(
                                    "Setup Wi-Fi",
                                    "The network a factory reset tablet joins when you scan the Setup QR code in the pairing dialog, so it can download the Guard. Optional: without it the tablet asks for a network by hand.",
                                    value = wifiSummary(data.wifi),
                                )
                            }
                        }
                    }

                    // ---- Docks ----
                    item { SectionHeading("Docks") }
                    item {
                        DocksGroup(
                            docks = docks.state.value,
                            serverUrlSet = data.serverUrl != null,
                            nav = nav,
                            onChanged = { docks.reload() },
                            onRetry = { docks.reload() },
                        )
                    }

                    // ---- Session ----
                    item { SectionHeading("Session") }
                    item {
                        ConnectedGroup {
                            row {
                                val serverVersion = (docks.state.value as? LoadState.Ready)?.value?.serverVersion?.takeIf { it > 0 }
                                RowText(
                                    "Signed in as admin",
                                    listOfNotNull(serverVersion?.let { "Ruthless v$it" }, "Admin app v${BuildConfig.REPO_VERSION}").joinToString(" · "),
                                )
                                Button(onClick = {
                                    app.scope.launch {
                                        // The token is forgotten here even when the Server cannot be reached.
                                        try {
                                            client.post("/api/admin/logout")
                                        } catch (_: IOException) {
                                        }
                                        app.session.signOut()
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                                    Text("Log out", softWrap = false)
                                }
                            }
                        }
                    }
                }
            }

            when (editing) {
                Editing.ServerUrl -> ServerUrlDialog(data.serverUrl, app.session.serverUrl, { editing = null }, { editing = null; clearing = Clearing.ServerUrl }, { saved(it) })
                Editing.TimeZone -> TimeZoneDialog(data.timeZone, { editing = null }, { saved(it) })
                Editing.Heartbeat -> HeartbeatDialog(data.heartbeatMs, { editing = null }, { saved(it) })
                Editing.QuickSignIn -> QuickSignInDialog(data.quick, { editing = null }, { editing = null; clearing = Clearing.QuickSignIn }, { saved(it) })
                Editing.Wifi -> WifiDialog(data.wifi, { editing = null }, { editing = null; clearing = Clearing.Wifi }, { saved(it) })
                null -> {}
            }
            clearing?.let { what ->
                ConfirmDialog(
                    title = what.title,
                    text = what.text,
                    confirmLabel = "Clear",
                    destructive = true,
                    onDismiss = { clearing = null },
                    onConfirm = {
                        scope.launch {
                            val failure = attempt(what.failed) {
                                when (what) {
                                    Clearing.ServerUrl -> client.saveServerUrl(null)
                                    Clearing.QuickSignIn -> client.clearQuick()
                                    Clearing.Wifi -> client.clearWifi()
                                }
                            }
                            settings.reload()
                            snack.showSnackbar(failure ?: what.done)
                        }
                    },
                )
            }
        }
    }
}

/** What is saved for Quick sign in, in words. */
internal fun quickSummary(q: QuickSignInDto): String = when {
    q.email == null && !q.passwordSet -> "Nothing is saved."
    else -> "${if (q.email != null) "The email is saved. " else ""}${if (q.passwordSet) "The password is saved and not shown again." else "No password is saved."}"
}

/** The Setup Wi-Fi card's value: the network, how it is secured, and whether a password is kept. */
internal fun wifiSummary(w: WifiDto): String {
    val ssid = w.ssid ?: return "Nothing is saved"
    val security = WifiRules.Security.of(w.security)
    val parts = listOfNotNull(
        ssid,
        if (security == WifiRules.Security.None) "Open" else security.label,
        if (security != WifiRules.Security.None) (if (w.passwordSet) "password saved" else "no password saved") else null,
        if (w.hidden) "hidden" else null,
    )
    return parts.joinToString(" · ")
}
