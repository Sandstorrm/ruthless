package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Dock
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.ui.ExGroup
import me.sandstorm.ruthless.admin.ui.ExTile
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.SectionTitle
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.springInOnce
import me.sandstorm.ruthless.admin.ui.toneAt
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.TimeoutSettings

// The settings of the editor: what the shared policy sets for everyone, or what a User overrides, one titled connected group
// per subject. Mirrors the top of the panel's policy-editor.tsx, volume-settings.tsx, docking-settings.tsx and pin-row.tsx.

internal const val UNSUPPORTED_SHARED = "No device can do this yet. Update the Guard app on your devices."
internal const val UNSUPPORTED_USER = "None of this User's devices can do this yet. Update the Guard app on them."

/** Shown with Block user switching, as in the panel. The Guard only manages its own Android user. */
private const val USER_SWITCHING_NOTE = "The Guard only manages its own Android user. Switching to another one, Guest above all, bypasses every restriction. Keep this on."

/** The settings as list items. */
fun LazyListScope.policySettingSections(
    key: String,
    state: PolicyEditorState,
    s: SavedPolicy,
    d: Draft,
    userName: String?,
    docking: DockingInfo?,
) {
    val note = if (s.isShared) UNSUPPORTED_SHARED else UNSUPPORTED_USER
    fun unsupported(cap: String) = if (s.supports(cap)) null else note

    fun section(id: String, title: String, index: Int, content: @Composable ColumnScope.() -> Unit) =
        item(key = "$key:$id") { Section(title, toneAt(index), "$key:$id", index, content) }

    section("rules", if (s.isShared) "Rules" else "Overrides for this User", 0) {
        if (s.isShared) SharedRules(state, s, d, ::unsupported) else UserRules(state, s, d, ::unsupported)
    }
    section("time", "Time", 1) {
        if (s.isShared) SharedTime(state, s, d, ::unsupported) else UserTime(state, s, d, ::unsupported)
    }
    section("sound", "Sound", 2) {
        if (s.isShared) SharedVolume(d.sharedVolume, s.supports("volume_caps"), unsupported("volume_caps")) { v -> state.edit { it.copy(sharedVolume = v) } }
        else UserVolumeSetting(d.userVolume, volumeFromRules(s.shared.rules ?: emptyList()), s.supports("volume_caps"), unsupported("volume_caps")) { v -> state.edit { it.copy(userVolume = v) } }
    }
    section("docking", "Docking", 3) {
        if (s.isShared) SharedDocking(d.sharedDocking, s.supports("docking"), unsupported("docking")) { c -> state.edit { it.copy(sharedDocking = c) } }
        else UserDockingSetting(d.userDocking, dockingFromRules(s.shared.rules ?: emptyList()), s.supports("docking"), unsupported("docking"), { v -> state.edit { it.copy(userDocking = v) } }) {
            // A change to a device is written at once, so the Server is read again.
            val app = LocalAdmin.current
            val scope = rememberCoroutineScope()
            DockingDevices(s, docking) { scope.launch { state.refresh(app.client) } }
        }
    }
    section("timeout", "Timeout", 4) {
        if (s.isShared) SharedTimeout(d.sharedTimeout ?: TimeoutSettings(), s.supports("timeout"), unsupported("timeout")) { t -> state.edit { it.copy(sharedTimeout = t) } }
        else UserTimeout(d.userTimeout ?: TimeoutSettings(), s.shared.timeout, s.supports("timeout"), unsupported("timeout")) { t -> state.edit { it.copy(userTimeout = t) } }
    }
    section("pin", "Offline panel", 5) { PinSetting(state, s, d, userName) }
}

/** A title and a connected group in [tone]; it springs in the first time it shows. */
@Composable
private fun LazyItemScope.Section(title: String, tone: Tone, id: String, index: Int, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalSettingTone provides tone) {
        Column(Modifier.animateItem().fillMaxWidth().springInOnce(id, index), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(title)
            ExGroup(content = content)
        }
    }
}

/** One tile of the group being drawn, in its tone. */
@Composable
internal fun SettingTile(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = ExTile(LocalSettingTone.current, modifier, content)

// ---- rules -------------------------------------------------------------------------------------------------------------

@Composable
private fun SharedRules(state: PolicyEditorState, s: SavedPolicy, d: Draft, unsupported: (String) -> String?) {
    val appBlock = s.supports("app_block")
    SettingTile {
        ChoiceSetting(
            "Mode", if (d.mode == SharedPolicy.Mode.WHITELIST) "Only listed apps are allowed." else "Listed apps are blocked.",
            listOf(ChoiceOption(SharedPolicy.Mode.WHITELIST, "Whitelist", appBlock), ChoiceOption(SharedPolicy.Mode.BLACKLIST, "Blacklist", appBlock)),
            d.mode, { m -> state.edit { it.copy(mode = m) } }, note = unsupported("app_block"), icon = Icons.Filled.Checklist,
        )
    }
    SettingTile {
        ChoiceSetting(
            "Blocked apps are", if (d.blockedBehaviour == SharedPolicy.BlockedBehaviour.HIDDEN) "Removed from the home screen." else "Shown greyed out (suspended).",
            listOf(ChoiceOption(SharedPolicy.BlockedBehaviour.HIDDEN, "Hidden", s.supports("app_hide")), ChoiceOption(SharedPolicy.BlockedBehaviour.GREYED, "Greyed out", s.supports("app_suspend"))),
            d.blockedBehaviour, { b -> state.edit { it.copy(blockedBehaviour = b) } }, note = (unsupported("app_hide") ?: unsupported("app_suspend"))?.let { "The other choice needs a newer Guard app on ${if (s.isShared) "your devices" else "this User's devices"}." }, icon = Icons.Filled.VisibilityOff,
        )
    }
    SettingTile {
        SwitchRow(
            "Block installs", "No app can be installed or added, from the Play Store, over ADB or any other route. Allowed while docked in a Dock with the screen off; the PIN screen on the device can lift it for 5 minutes.",
            d.sharedInstalls, { on -> state.edit { it.copy(sharedInstalls = on) } }, enabled = s.supports("block_installs"), note = unsupported("block_installs"), icon = Icons.Filled.InstallMobile,
        )
    }
    SettingTile {
        SwitchRow(
            "Block user switching", USER_SWITCHING_NOTE,
            d.sharedSwitching, { on -> state.edit { it.copy(sharedSwitching = on) } }, enabled = s.supports("block_user_switching"), note = unsupported("block_user_switching"), icon = Icons.Filled.SwitchAccount,
        )
    }
}

/** A Default / On / Off row, where Default says what the shared policy has. */
@Composable
private fun TriSetting(label: String, hint: String, sharedOn: Boolean, value: Tri, enabled: Boolean, note: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, onChange: (Tri) -> Unit) {
    ChoiceSetting(
        label, hint,
        listOf(ChoiceOption(Tri.Inherit, "Default ${if (sharedOn) "On" else "Off"}", enabled), ChoiceOption(Tri.On, "On", enabled), ChoiceOption(Tri.Off, "Off", enabled)),
        value, onChange, note = note, icon = icon,
    )
}

@Composable
private fun UserRules(state: PolicyEditorState, s: SavedPolicy, d: Draft, unsupported: (String) -> String?) {
    val shared = s.shared
    SettingTile {
        Text(
            "Shared policy: ${(shared.mode ?: SharedPolicy.Mode.WHITELIST).name.lowercase()}, blocked apps are ${(shared.blockedBehaviour ?: SharedPolicy.BlockedBehaviour.HIDDEN).name.lowercase()}. Set on the Policy page. Default below means whatever the shared policy says for that app.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SettingTile {
        TriSetting(
            "Block installs", "No app can be installed or added, over ADB included. Allowed while docked in a Dock with the screen off; the PIN screen can lift it for 5 minutes. Default follows the shared policy.",
            shared.restrictions?.blockInstalls ?: true, d.userInstalls, s.supports("block_installs"), unsupported("block_installs"), Icons.Filled.InstallMobile,
        ) { v -> state.edit { it.copy(userInstalls = v) } }
    }
    SettingTile {
        TriSetting(
            "Block user switching", "$USER_SWITCHING_NOTE Default follows the shared policy.",
            shared.restrictions?.blockUserSwitching ?: true, d.userSwitching, s.supports("block_user_switching"), unsupported("block_user_switching"), Icons.Filled.SwitchAccount,
        ) { v -> state.edit { it.copy(userSwitching = v) } }
    }
}

// ---- daily reset -------------------------------------------------------------------------------------------------------

@Composable
private fun SharedTime(state: PolicyEditorState, s: SavedPolicy, d: Draft, unsupported: (String) -> String?) {
    SettingTile {
        ValueSetting("Daily reset", "When daily limits start counting again. It follows each device's own time zone.", note = unsupported("rules_engine"), icon = Icons.Filled.Restore) {
            TimeField("Daily reset time", d.sharedReset, { t -> state.edit { it.copy(sharedReset = t) } }, enabled = s.supports("rules_engine"))
        }
    }
}

@Composable
private fun UserTime(state: PolicyEditorState, s: SavedPolicy, d: Draft, unsupported: (String) -> String?) {
    val rules = s.supports("rules_engine")
    val sharedReset = s.shared.dailyResetTime ?: DEFAULT_RESET
    SettingTile {
        ChoiceSetting(
            "Daily reset", "When daily limits start counting again. Default follows the shared policy.",
            listOf(ChoiceOption(false, "Default $sharedReset", rules), ChoiceOption(true, "Custom", rules)),
            d.userReset != null, { custom -> state.edit { it.copy(userReset = if (custom) (it.userReset ?: sharedReset) else null) } }, note = unsupported("rules_engine"), icon = Icons.Filled.Restore,
        )
    }
    if (d.userReset != null) {
        SettingTile {
            ValueSetting("Reset time", "Daily limits start counting again at this time, on each device's own clock.") {
                TimeField("Daily reset time", d.userReset, { t -> state.edit { it.copy(userReset = t) } })
            }
        }
    }
}

// ---- volume ------------------------------------------------------------------------------------------------------------

/** A cap as the sliders show it: headphones never above the media cap, and stored only when lower. */
private fun tidy(max: Int, phones: Int) = VolumeCap(max, phones.takeIf { it < max })

@Composable
private fun VolumeSliders(cap: VolumeCap, enabled: Boolean, onChange: (VolumeCap) -> Unit) {
    val phones = cap.headphoneMaxPercent ?: cap.maxPercent
    SettingTile {
        SettingHead("Media", "The loudest music, video and game sound can get, as a share of the device's range.", Icons.Filled.MusicNote)
        PercentSlider("Media volume cap", cap.maxPercent, { onChange(tidy(it, phones)) }, 100, enabled = enabled)
    }
    SettingTile {
        SettingHead("Headphones", "While the sound goes to headphones, wired or Bluetooth (a Bluetooth speaker counts too). Never above the media cap.", Icons.Filled.Headphones)
        PercentSlider("Headphone volume cap", phones, { onChange(tidy(cap.maxPercent, it)) }, cap.maxPercent, enabled = enabled)
    }
}

/** The shared policy's volume cap: a switch, and the two sliders while it is on. */
@Composable
private fun SharedVolume(value: VolumeCap?, enabled: Boolean, note: String?, onChange: (VolumeCap?) -> Unit) {
    SettingTile {
        SwitchRow("Volume cap", "The device lowers the media volume again if it goes over.", value != null, { on -> onChange(if (on) VolumeCap(FIRST_CAP) else null) }, enabled = enabled, note = note, icon = Icons.Filled.VolumeUp)
    }
    if (value != null) VolumeSliders(value, enabled, onChange)
}

/** A User's volume cap: Default (follows the shared policy), On (their own sliders, starting as the shared ones) or Off. */
@Composable
private fun UserVolumeSetting(value: UserVolume, shared: VolumeCap?, enabled: Boolean, note: String?, onChange: (UserVolume) -> Unit) {
    val kind = when (value) { UserVolume.Default -> 0; UserVolume.Off -> 2; is UserVolume.Set -> 1 }
    SettingTile {
        ChoiceSetting(
            "Volume cap", "The device lowers the media volume again if it goes over. Default follows the shared policy (${describeVolume(shared).lowercase()}).",
            listOf(ChoiceOption(0, "Default ${if (shared != null) "On" else "Off"}", enabled), ChoiceOption(1, "On", enabled), ChoiceOption(2, "Off", enabled)),
            kind, { k -> onChange(when (k) { 0 -> UserVolume.Default; 1 -> UserVolume.Set(shared ?: VolumeCap(FIRST_CAP)); else -> UserVolume.Off }) }, note = note, icon = Icons.Filled.VolumeUp,
        )
    }
    if (value is UserVolume.Set) VolumeSliders(value.cap, enabled) { onChange(UserVolume.Set(it)) }
}

// ---- docking -----------------------------------------------------------------------------------------------------------

@Composable
private fun DockingFields(config: DockingConfig, enabled: Boolean, onChange: (DockingConfig) -> Unit) {
    val penalty = config.penalty
    SettingTile {
        ValueSetting("Docked by", "The device has to be docked, and charging, at this time of day. The Server's time zone is set in Settings.", icon = Icons.Filled.Alarm) {
            TimeField("Docking deadline", config.deadline, { onChange(config.copy(deadline = it)) }, enabled = enabled)
        }
    }
    SettingTile {
        ValueSetting("Stay docked for", if (config.durationMinutes > 0) "The device must stay docked for ${config.durationMinutes} min after the deadline." else "0 means docked at the deadline is enough.", icon = Icons.Filled.Timer) {
            NumberField("Minutes", config.durationMinutes, { onChange(config.copy(durationMinutes = it)) }, 0, 1440, enabled = enabled, suffix = "min")
        }
    }
    SettingTile {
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
            icon = Icons.Filled.GppBad,
        )
    }
    if (penalty is PenaltyChoice.SubtractTime) {
        SettingTile {
            ValueSetting("Time to subtract", null) {
                NumberField("Minutes", penalty.minutes, { onChange(config.copy(penalty = PenaltyChoice.SubtractTime(it))) }, 1, 1440, enabled = enabled, suffix = "min")
            }
        }
    }
}

private const val DOCKING_HINT = "Needs a Dock. Checked by the Server at the deadline. A device that was not docked gets a penalty for the next day. A device can be left out on its User's page."

/** The shared policy's docking rule: a switch, and its settings while it is on. */
@Composable
private fun SharedDocking(value: DockingConfig?, enabled: Boolean, note: String?, onChange: (DockingConfig?) -> Unit) {
    SettingTile {
        SwitchRow("Docking rule", DOCKING_HINT, value != null, { on -> onChange(if (on) FIRST_DOCKING else null) }, enabled = enabled, note = note, icon = Icons.Filled.Dock)
    }
    if (value != null) DockingFields(value, enabled, onChange)
}

/**
 * A User's docking rule: Default (follows the shared policy), On (their own settings, which start as the shared ones) or Off.
 * While the rule is on for them, the group holds its settings (when they are their own) and [devices]: where their devices stand.
 */
@Composable
private fun UserDockingSetting(value: UserDocking, shared: DockingConfig?, enabled: Boolean, note: String?, onChange: (UserDocking) -> Unit, devices: @Composable () -> Unit) {
    val on = value is UserDocking.Set || (value == UserDocking.Default && shared != null)
    SettingTile {
        ChoiceSetting(
            "Docking rule", "Needs a Dock. Default follows the shared policy (${describeDocking(shared).lowercase()}).",
            listOf(ChoiceOption(0, "Default ${if (shared != null) "On" else "Off"}", enabled), ChoiceOption(1, "On", enabled), ChoiceOption(2, "Off", enabled)),
            when (value) { UserDocking.Default -> 0; is UserDocking.Set -> 1; UserDocking.Off -> 2 },
            { k -> onChange(when (k) { 0 -> UserDocking.Default; 1 -> UserDocking.Set(shared ?: FIRST_DOCKING); else -> UserDocking.Off }) }, note = note, icon = Icons.Filled.Dock,
        )
    }
    if (on) {
        if (value is UserDocking.Set) DockingFields(value.config, enabled) { onChange(UserDocking.Set(it)) }
        devices()
    }
}

// ---- the offline PIN ---------------------------------------------------------------------------------------------------

/**
 * The offline PIN. It is not optional: the shared policy always has one and shows it as a field. A User is Default (the
 * shared PIN) or Own PIN, and choosing Own PIN fills in a random one to start from. Nothing is sent from here: the editor
 * keeps the choice with its other edits and the Save bar writes it.
 */
@Composable
private fun PinSetting(state: PolicyEditorState, s: SavedPolicy, d: Draft, userName: String?) {
    val invalid = state.pinTried && !validPin(d.pinDigits)
    val note = if (invalid) "A PIN is 4 to 8 digits." else "4 to 8 digits. Devices only receive a hash of it."
    val field: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PinField(d.pinDigits, { state.editPin(it) }, invalid)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (s.isShared) {
        SettingTile {
            ValueSetting("Offline PIN", "Opens the offline panel on every device, unless a User has their own.", icon = Icons.Filled.Pin) {}
            field()
        }
    } else {
        SettingTile {
            ChoiceSetting(
                "Offline PIN", "Default uses the shared PIN. Own PIN is one just for ${userName ?: "this User"}.",
                listOf(ChoiceOption(PinMode.Default, "Default"), ChoiceOption(PinMode.On, "Own PIN")),
                d.pinMode,
                { m ->
                    state.edit { it.copy(pinMode = m) }
                    if (m == PinMode.On && state.draft?.pinDigits.isNullOrEmpty()) state.editPin(randomPin())
                },
                icon = Icons.Filled.Pin,
            )
        }
        if (d.pinMode == PinMode.On) SettingTile { field() }
    }
}
