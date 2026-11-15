package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.core.model.SharedPolicy

// The settings card of the editor: what the shared policy sets for everyone, or what a User overrides. Mirrors the top of the
// panel's policy-editor.tsx, volume-settings.tsx, docking-settings.tsx and pin-row.tsx.

private const val UNSUPPORTED_SHARED = "No device reports this capability."
private const val UNSUPPORTED_USER = "No device of this User reports this capability."

/** The Play Store row sits under Block installs. It is worded Disable Play Store, the other way round from the stored `playStoreEnabled`. */
private fun storeHint(isShared: Boolean, installsBlocked: Boolean) =
    "On: the Play Store is hidden, and only shows while docked with the screen off, so apps update overnight but nobody can open it. Off: it is always there." +
        (if (isShared) "" else " Default follows the shared policy.") +
        (if (installsBlocked) " Installs are blocked, so with the store available, apps still only install while docked with the screen off." else "")

@Composable
fun SettingsCard(state: PolicyEditorState, s: SavedPolicy, d: Draft, userName: String?, docking: DockingInfo?, onRefresh: () -> Unit) {
    val note = if (s.isShared) UNSUPPORTED_SHARED else UNSUPPORTED_USER
    fun unsupported(cap: String) = if (s.supports(cap)) null else note
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (s.isShared) "Shared policy" else "Overrides for this User", style = MaterialTheme.typography.titleMedium)
            if (s.isShared) SharedSettings(state, s, d, ::unsupported) else UserSettings(state, s, d, docking, ::unsupported, onRefresh)
            PinSetting(state, s, d, userName)
        }
    }
}

@Composable
private fun SharedSettings(state: PolicyEditorState, s: SavedPolicy, d: Draft, unsupported: (String) -> String?) {
    val appBlock = s.supports("app_block")
    ChoiceSetting(
        "Mode", if (d.mode == SharedPolicy.Mode.WHITELIST) "Only listed apps are allowed." else "Listed apps are blocked.",
        listOf(ChoiceOption(SharedPolicy.Mode.WHITELIST, "Whitelist", appBlock), ChoiceOption(SharedPolicy.Mode.BLACKLIST, "Blacklist", appBlock)),
        d.mode, { m -> state.edit { it.copy(mode = m) } },
    )
    ChoiceSetting(
        "Blocked apps are", if (d.blockedBehaviour == SharedPolicy.BlockedBehaviour.HIDDEN) "Removed from the home screen." else "Shown greyed out (suspended).",
        listOf(ChoiceOption(SharedPolicy.BlockedBehaviour.HIDDEN, "Hidden", s.supports("app_hide")), ChoiceOption(SharedPolicy.BlockedBehaviour.GREYED, "Greyed out", s.supports("app_suspend"))),
        d.blockedBehaviour, { b -> state.edit { it.copy(blockedBehaviour = b) } },
    )
    SwitchRow(
        "Block installs", "No app can be installed or added, from the Play Store, over ADB or any other route. Allowed while docked with the screen off; the PIN screen on the tablet can lift it for 5 minutes.",
        d.sharedInstalls, { on -> state.edit { it.copy(sharedInstalls = on) } }, enabled = s.supports("block_installs"), note = unsupported("block_installs"),
    )
    SwitchRow(
        "Disable Play Store", storeHint(true, d.sharedInstalls), !d.sharedPlayStore, { disabled -> state.edit { it.copy(sharedPlayStore = !disabled) } },
        enabled = s.supports("play_store_toggle"), note = unsupported("play_store_toggle"),
    )
    ValueSetting("Daily reset", "When daily limits start counting again. It follows each device's own time zone.", note = if (s.supports("rules_engine")) null else unsupported("rules_engine")) {
        TimeField("Daily reset time", d.sharedReset, { t -> state.edit { it.copy(sharedReset = t) } }, enabled = s.supports("rules_engine"))
    }
    SharedVolume(d.sharedVolume, s.supports("volume_caps"), unsupported("volume_caps")) { v -> state.edit { it.copy(sharedVolume = v) } }
    SharedDocking(d.sharedDocking, s.supports("docking"), unsupported("docking")) { c -> state.edit { it.copy(sharedDocking = c) } }
}

@Composable
private fun UserSettings(state: PolicyEditorState, s: SavedPolicy, d: Draft, docking: DockingInfo?, unsupported: (String) -> String?, onRefresh: () -> Unit) {
    val shared = s.shared
    val sharedRules = shared.rules ?: emptyList()
    val initialInstalls = shared.restrictions?.blockInstalls ?: true
    Text(
        "Shared policy: ${(shared.mode ?: SharedPolicy.Mode.WHITELIST).name.lowercase()}, blocked apps are ${(shared.blockedBehaviour ?: SharedPolicy.BlockedBehaviour.HIDDEN).name.lowercase()}. Set on the Policy page. Default below means whatever the shared policy says for that app.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp),
    )
    val installs = s.supports("block_installs")
    ChoiceSetting(
        "Block installs", "No app can be installed or added, over ADB included. Allowed while docked with the screen off; the PIN screen can lift it for 5 minutes. Default follows the shared policy.",
        listOf(ChoiceOption(Tri.Inherit, "Default ${if (initialInstalls) "On" else "Off"}", installs), ChoiceOption(Tri.On, "On", installs), ChoiceOption(Tri.Off, "Off", installs)),
        d.userInstalls, { v -> state.edit { it.copy(userInstalls = v) } }, note = unsupported("block_installs"),
    )
    val installsBlocked = when (d.userInstalls) { Tri.Inherit -> initialInstalls; Tri.On -> true; Tri.Off -> false }
    val store = s.supports("play_store_toggle")
    val sharedStore = shared.playStoreEnabled ?: true
    // Stored as `playStoreEnabled`, shown the other way round: On means disabled.
    ChoiceSetting(
        "Disable Play Store", storeHint(false, installsBlocked),
        listOf(ChoiceOption(Tri.Inherit, "Default ${if (sharedStore) "Off" else "On"}", store), ChoiceOption(Tri.On, "On", store), ChoiceOption(Tri.Off, "Off", store)),
        when (d.userPlayStore) { Tri.Inherit -> Tri.Inherit; Tri.On -> Tri.Off; Tri.Off -> Tri.On },
        { v -> state.edit { it.copy(userPlayStore = when (v) { Tri.Inherit -> Tri.Inherit; Tri.On -> Tri.Off; Tri.Off -> Tri.On }) } }, note = unsupported("play_store_toggle"),
    )
    val rules = s.supports("rules_engine")
    val sharedReset = shared.dailyResetTime ?: DEFAULT_RESET
    ChoiceSetting(
        "Daily reset", "When daily limits start counting again. Default follows the shared policy.",
        listOf(ChoiceOption(false, "Default $sharedReset", rules), ChoiceOption(true, "Custom", rules)),
        d.userReset != null, { custom -> state.edit { it.copy(userReset = if (custom) (it.userReset ?: sharedReset) else null) } }, note = unsupported("rules_engine"),
    )
    if (d.userReset != null) {
        Subsection {
            ValueSetting("Reset time", "Daily limits start counting again at this time, on each device's own clock.") {
                TimeField("Daily reset time", d.userReset, { t -> state.edit { it.copy(userReset = t) } })
            }
        }
    }
    UserVolumeSetting(d.userVolume, volumeFromRules(sharedRules), s.supports("volume_caps"), unsupported("volume_caps")) { v -> state.edit { it.copy(userVolume = v) } }
    UserDockingSetting(d.userDocking, dockingFromRules(sharedRules), s.supports("docking"), unsupported("docking"), { v -> state.edit { it.copy(userDocking = v) } }) {
        DockingDevices(s, docking, onRefresh)
    }
}

// ---- volume ------------------------------------------------------------------------------------------------------------

/** A cap as the sliders show it: headphones never above the media cap, and stored only when lower. */
private fun tidy(max: Int, phones: Int) = VolumeCap(max, phones.takeIf { it < max })

@Composable
private fun VolumeSliders(cap: VolumeCap, enabled: Boolean, onChange: (VolumeCap) -> Unit) {
    val phones = cap.headphoneMaxPercent ?: cap.maxPercent
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingText("Media", "The loudest music, video and game sound can get, as a share of the tablet's range.")
        PercentSlider("Media volume cap", cap.maxPercent, { onChange(tidy(it, phones)) }, 100, enabled = enabled)
        SettingText("Headphones", "While the sound goes to headphones, wired or Bluetooth (a Bluetooth speaker counts too). Never above the media cap.")
        PercentSlider("Headphone volume cap", phones, { onChange(tidy(cap.maxPercent, it)) }, cap.maxPercent, enabled = enabled)
    }
}

/** The shared policy's volume cap: a switch, and the two sliders while it is on. */
@Composable
private fun SharedVolume(value: VolumeCap?, enabled: Boolean, note: String?, onChange: (VolumeCap?) -> Unit) {
    SwitchRow("Volume cap", "The tablet lowers the media volume again if it goes over.", value != null, { on -> onChange(if (on) VolumeCap(FIRST_CAP) else null) }, enabled = enabled, note = note)
    if (value != null) Subsection { VolumeSliders(value, enabled, onChange) }
}

/** A User's volume cap: Default (follows the shared policy), On (their own sliders, starting as the shared ones) or Off. */
@Composable
private fun UserVolumeSetting(value: UserVolume, shared: VolumeCap?, enabled: Boolean, note: String?, onChange: (UserVolume) -> Unit) {
    val kind = when (value) { UserVolume.Default -> 0; UserVolume.Off -> 2; is UserVolume.Set -> 1 }
    ChoiceSetting(
        "Volume cap", "The tablet lowers the media volume again if it goes over. Default follows the shared policy (${describeVolume(shared).lowercase()}).",
        listOf(ChoiceOption(0, "Default ${if (shared != null) "On" else "Off"}", enabled), ChoiceOption(1, "On", enabled), ChoiceOption(2, "Off", enabled)),
        kind, { k -> onChange(when (k) { 0 -> UserVolume.Default; 1 -> UserVolume.Set(shared ?: VolumeCap(FIRST_CAP)); else -> UserVolume.Off }) }, note = note,
    )
    if (value is UserVolume.Set) Subsection { VolumeSliders(value.cap, enabled) { onChange(UserVolume.Set(it)) } }
}

// ---- docking -----------------------------------------------------------------------------------------------------------

@Composable
private fun DockingFields(config: DockingConfig, enabled: Boolean, onChange: (DockingConfig) -> Unit) {
    val penalty = config.penalty
    ValueSetting("Docked by", "The tablet has to be docked, and charging, at this time of day. The Server's time zone is set in Settings.") {
        TimeField("Docking deadline", config.deadline, { onChange(config.copy(deadline = it)) }, enabled = enabled)
    }
    ValueSetting("Stay docked for", if (config.durationMinutes > 0) "The tablet must stay docked for ${config.durationMinutes} min after the deadline." else "0 means docked at the deadline is enough.") {
        NumberField("Minutes", config.durationMinutes, { onChange(config.copy(durationMinutes = it)) }, 0, 1440, enabled = enabled, suffix = "min")
    }
    ChoiceSetting(
        "If it is not docked",
        when (penalty) {
            PenaltyChoice.RestrictedDay -> "The next day, only always-on apps work until the daily reset."
            PenaltyChoice.None -> "Nothing happens. A miss is still written to the log."
            is PenaltyChoice.SubtractTime -> "The next day, this much comes off every daily limit."
        },
        listOf(ChoiceOption(0, "Subtract time", enabled), ChoiceOption(1, "Restricted day", enabled), ChoiceOption(2, "No penalty", enabled)),
        when (penalty) { is PenaltyChoice.SubtractTime -> 0; PenaltyChoice.RestrictedDay -> 1; PenaltyChoice.None -> 2 },
        { k -> onChange(config.copy(penalty = when (k) { 0 -> PenaltyChoice.SubtractTime(30); 1 -> PenaltyChoice.RestrictedDay; else -> PenaltyChoice.None })) },
    )
    if (penalty is PenaltyChoice.SubtractTime) {
        ValueSetting("Time to subtract", null) {
            NumberField("Minutes", penalty.minutes, { onChange(config.copy(penalty = PenaltyChoice.SubtractTime(it))) }, 1, 1440, enabled = enabled, suffix = "min")
        }
    }
}

/** The shared policy's docking rule: a switch, and its settings while it is on. */
@Composable
private fun SharedDocking(value: DockingConfig?, enabled: Boolean, note: String?, onChange: (DockingConfig?) -> Unit) {
    SwitchRow(
        "Docking rule", "Checked by the Server with a Dock, at the deadline. A tablet that was not docked gets a penalty for the next day. A device can be left out on its User's page.",
        value != null, { on -> onChange(if (on) FIRST_DOCKING else null) }, enabled = enabled, note = note,
    )
    if (value != null) Subsection { DockingFields(value, enabled, onChange) }
}

/**
 * A User's docking rule: Default (follows the shared policy), On (their own settings, which start as the shared ones) or Off.
 * While the rule is on for them, a subsection holds its settings (when they are their own) and [devices]: where their devices stand.
 */
@Composable
private fun UserDockingSetting(value: UserDocking, shared: DockingConfig?, enabled: Boolean, note: String?, onChange: (UserDocking) -> Unit, devices: @Composable () -> Unit) {
    val on = value is UserDocking.Set || (value == UserDocking.Default && shared != null)
    ChoiceSetting(
        "Docking rule", "Default follows the shared policy (${describeDocking(shared).lowercase()}).",
        listOf(ChoiceOption(0, "Default ${if (shared != null) "On" else "Off"}", enabled), ChoiceOption(1, "On", enabled), ChoiceOption(2, "Off", enabled)),
        when (value) { UserDocking.Default -> 0; is UserDocking.Set -> 1; UserDocking.Off -> 2 },
        { k -> onChange(when (k) { 0 -> UserDocking.Default; 1 -> UserDocking.Set(shared ?: FIRST_DOCKING); else -> UserDocking.Off }) }, note = note,
    )
    if (on) {
        Subsection {
            if (value is UserDocking.Set) DockingFields(value.config, enabled) { onChange(UserDocking.Set(it)) }
            devices()
        }
    }
}

// ---- the offline PIN ---------------------------------------------------------------------------------------------------

/**
 * The offline PIN as a row in the settings card, worded like the others: a switch in the shared policy, Default / On / Off for a
 * User (On is their own PIN, Off is none at all). The PIN itself is typed under it while the row is on. Nothing is sent from
 * here: the editor keeps the choice with its other edits and the Save bar writes it.
 */
@Composable
private fun PinSetting(state: PolicyEditorState, s: SavedPolicy, d: Draft, userName: String?) {
    val hint = if (s.isShared) "Opens the offline panel on every tablet, unless a User has their own."
    else "Default uses the shared PIN. On is a PIN of their own for ${userName ?: "this User"}. Off gives their tablets no PIN at all."
    if (s.isShared) {
        SwitchRow("Offline PIN", hint, d.pinMode == PinMode.On, { on -> state.edit { it.copy(pinMode = if (on) PinMode.On else PinMode.Default) } })
    } else {
        ChoiceSetting(
            "Offline PIN", hint,
            listOf(ChoiceOption(PinMode.Default, "Default ${if (s.sharedPinSet) "On" else "Off"}"), ChoiceOption(PinMode.On, "On"), ChoiceOption(PinMode.Off, "Off")),
            d.pinMode, { m -> state.edit { it.copy(pinMode = m) } },
        )
    }
    if (d.pinMode == PinMode.On) {
        val invalid = state.pinTried && !validPin(d.pinDigits)
        var shown by remember { mutableStateOf(false) }
        Subsection {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = d.pinDigits,
                    onValueChange = { state.editPin(it.filter { c -> c.isDigit() }.take(8)) },
                    label = { Text("PIN") },
                    supportingText = { Text(if (invalid) "A PIN is 4 to 8 digits." else "4 to 8 digits. Tablets only receive a hash of it.") },
                    isError = invalid,
                    singleLine = true,
                    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { shown = !shown }, Modifier.padding(top = 4.dp).semantics { contentDescription = if (shown) "Hide PIN" else "Show PIN" }) {
                    Icon(if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = null)
                }
            }
        }
    }
}
