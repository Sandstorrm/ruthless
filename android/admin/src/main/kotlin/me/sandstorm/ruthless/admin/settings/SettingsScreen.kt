package me.sandstorm.ruthless.admin.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.versionLabel
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.BuildConfig
import me.sandstorm.ruthless.admin.alerts.NotificationsCard
import me.sandstorm.ruthless.admin.ui.ConfirmDialog
import me.sandstorm.ruthless.admin.ui.ExErrorTonalButton
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoaderContent
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ScreenPadding
import me.sandstorm.ruthless.admin.ui.ThemeMode
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.springIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius

/** What a Clear button is about to forget, so one confirm dialog serves all of them. */
private enum class Clearing(val title: String, val text: String, val done: String, val failed: String) {
    ServerUrl("Clear the Server URLs?", "Pairing QR codes and the Add a Dock command need one, so they stop working until you save one again.", "Server URLs cleared.", "Could not clear."),
    QuickSignIn("Clear Quick sign in?", "Forgets the saved email and password. It stays switched on or off as it is.", "Quick sign in cleared.", "Could not clear it."),
    Wifi("Clear the Setup Wi-Fi?", "Forgets the network and its password. The Setup QR code then leaves the Wi-Fi to be joined by hand.", "Wi-Fi cleared.", "Could not clear it."),
}

private enum class Editing { ServerUrl, TimeZone, Heartbeat, QuickSignIn, Wifi }

/** Settings, mirroring the panel's page: Appearance, Notifications, Server, Devices, Quick sign in, Docks and the session. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    /** Saves a switch, reloads, and says what happened. Returns false when it failed, which puts the switch back. */
    suspend fun saveSwitch(done: String, save: suspend () -> Unit): Boolean {
        val failure = attempt("Could not save.") { save() }
        settings.reload()
        scope.launch { snack.showSnackbar(failure ?: done) }
        return failure == null
    }

    Screen(title = "Settings", subtitle = "Make the app yours, and sign out.") {
        LoaderContent(settings) { data ->
            val docksPlace = remember { BringIntoViewRequester() }
            val lit = remember { Animatable(0f) }
            val litColor = MaterialTheme.colorScheme.primary
            // ---- Appearance: this app's own theme (the panel's palette is the wallpaper's here) ----
            val appearance: @Composable () -> Unit = {
                SettingsSection("Appearance", Icons.Filled.Palette, Tone.Primary, Modifier.springIn(0)) {
                    ConnectedGroup {
                        row {
                            RowText("Theme", "Follow your device, or stay light or dark.")
                            Choice(
                                ThemeMode.entries, ThemeChoice.current(context), { it.name }, { ThemeChoice.set(context, it) },
                                icon = {
                                    when (it) {
                                        ThemeMode.System -> Icons.Filled.SettingsBrightness
                                        ThemeMode.Light -> Icons.Filled.LightMode
                                        ThemeMode.Dark -> Icons.Filled.DarkMode
                                    }
                                },
                            )
                        }
                    }
                }
            }

            val notifications: @Composable () -> Unit = { Box(Modifier.springIn(1)) { NotificationsCard() } }

            // ---- Server ----
            val server: @Composable () -> Unit = {
                SettingsSection("Server", Icons.Filled.Dns, Tone.Tertiary, Modifier.springIn(2)) {
                    ConnectedGroup {
                        row(onClick = { editing = Editing.ServerUrl }) {
                            ValueRow(
                                if (data.serverUrls.size > 1) "Server URLs" else "Server URL",
                                value = data.serverUrls.joinToString("\n").ifEmpty { "Not saved yet" },
                                supporting = "How devices reach this Server, in the order they try. The first is the one pairing QR codes and Docks use, so use addresses devices can open, not localhost.",
                            )
                        }
                        row(onClick = { editing = Editing.TimeZone }) {
                            ValueRow(
                                "Time zone",
                                value = data.timeZone,
                                supporting = "Docking deadlines and the nightly token rotation are times of day. The Server runs in its own zone, so tell it yours. It should match the devices' zone.",
                            )
                        }
                    }
                }
            }

            // ---- Devices ----
            val devices: @Composable () -> Unit = {
                SettingsSection("Devices", Icons.Filled.Devices, Tone.Primary, Modifier.springIn(3)) {
                    ConnectedGroup {
                        row(onClick = { editing = Editing.Heartbeat }) {
                            ValueRow(
                                "Heartbeat",
                                value = Heartbeat.describe(data.heartbeatMs),
                                supporting = "How often each Guard tells the Server it is alive, with its battery. A device counts as offline after 2.5 intervals without one (never less than 11 minutes).",
                            )
                        }
                        row {
                            SwitchRow(
                                "Time used under a grant counts towards daily limits",
                                "On: an app that is used while it has a timed grant also uses up its daily limit. Off: a grant is extra time outside the rules, and the limit does not see it. A grant runs for its full time from the moment it is given, whether or not the app is open.",
                                checked = data.countGrants,
                                onChange = { next ->
                                    saveSwitch(if (next) "Time used under a grant now counts towards daily limits." else "Time used under a grant no longer counts towards daily limits.") { client.saveGrants(next) }
                                },
                            )
                        }
                        row {
                            SwitchRow(
                                "Play Store auto-updates while docked",
                                "Needs a Dock. On: while a device is docked with its screen off, the Play Store is available even if the app lists block it, so it can auto-update apps overnight. It is blocked again when the screen turns on, so nobody can open it. Off: it follows the app lists.",
                                checked = data.playStoreWhileDocked,
                                onChange = { next ->
                                    saveSwitch(if (next) "The Play Store can now auto-update apps while a device is docked." else "The Play Store follows the app lists while a device is docked.") { client.savePlayStore(next) }
                                },
                            )
                        }
                        row(onClick = { editing = Editing.Wifi }) {
                            ValueRow(
                                "Setup Wi-Fi",
                                value = wifiSummary(data.wifi),
                                supporting = "The network a factory reset device joins when you scan the Setup QR code in the pairing dialog, so it can download the Guard. Optional: without it the device asks for a network by hand.",
                            )
                        }
                    }
                }
            }

            // ---- Quick sign in ----
            val quickSignIn: @Composable () -> Unit = {
                SettingsSection("Quick sign in", Icons.Filled.Key, Tone.Secondary, Modifier.springIn(4)) {
                    ConnectedGroup {
                        row {
                            SwitchRow(
                                "Quick sign in",
                                "Needs a Dock. One email and password for every device, so you can sign a device in without typing on it. It can be a family account: one Google account shared by the devices, for the Play Store.",
                                checked = data.quick.enabled,
                                onChange = { next -> saveSwitch(if (next) "Quick sign in is on." else "Quick sign in is off.") { client.saveQuickEnabled(next) } },
                            )
                        }
                        if (data.quick.enabled) {
                            row(onClick = { editing = Editing.QuickSignIn }) {
                                ValueRow("Email and password", data.quick.email ?: "No email saved", quickSummary(data.quick))
                            }
                        }
                    }
                }
            }

            val dockList: @Composable () -> Unit = {
                DocksGroup(
                    docks = docks.state.value,
                    serverUrlSet = data.serverUrl != null,
                    nav = nav,
                    onChanged = { docks.reload() },
                    onRetry = { docks.reload() },
                    modifier = Modifier.springIn(5).bringIntoViewRequester(docksPlace).drawWithContent {
                        drawContent()
                        if (lit.value > 0f) drawRoundRect(litColor.copy(alpha = 0.24f * lit.value), cornerRadius = CornerRadius(32.dp.toPx()))
                    },
                )
            }
            // A "Dock" link lands here: once the page is laid out, the Docks are scrolled into view and lit up for a moment.
            LaunchedEffect(nav.showDocks) {
                if (nav.showDocks) {
                    delay(400)
                    docksPlace.bringIntoView()
                    lit.snapTo(1f)
                    delay(1_000)
                    lit.animateTo(0f, tween(800))
                    nav.showDocks = false // Last: it restarts this effect.
                }
            }

            // ---- Session ----
            val serverVersion = (docks.state.value as? LoadState.Ready)?.value?.serverVersion?.takeIf { it > 0 }
            val session: @Composable () -> Unit = {
                Column(Modifier.springIn(6), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsSection("Session", Icons.Filled.AccountCircle, Tone.Neutral) {
                        ConnectedGroup { row { RowText("Signed in as admin") } }
                        ExErrorTonalButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                app.scope.launch {
                                    // The token is forgotten here even when the Server cannot be reached.
                                    try {
                                        client.post("/api/admin/logout")
                                    } catch (_: IOException) {
                                    }
                                    app.session.signOut()
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, Modifier.size(24.dp))
                            Text("Log out", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMediumEmphasized, softWrap = false)
                        }
                    }
                    Text(
                        listOfNotNull(serverVersion?.let { "Ruthless v${versionLabel(it)}" }, "Admin app v${versionLabel(BuildConfig.REPO_VERSION)}").joinToString(" · ") + "\nFirm, but fair.",
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val wide = maxWidth >= 840.dp
                // A plain scrolling column, not a lazy one: there are few sections, and this way they arrive once and never replay on scroll.
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (wide) {
                        Row(Modifier.widthIn(max = 1200.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { appearance(); notifications(); server(); session() }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { devices(); quickSignIn(); dockList() }
                        }
                    } else {
                        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            appearance(); notifications(); server(); devices(); quickSignIn(); dockList(); session()
                        }
                    }
                }
            }

            when (editing) {
                Editing.ServerUrl -> ServerUrlDialog(data.serverUrls, app.session.serverUrl, { editing = null }, { editing = null; clearing = Clearing.ServerUrl }, { saved(it) })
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
                                    Clearing.ServerUrl -> client.saveServerUrls(emptyList())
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
