package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.sandstorm.ruthless.core.model.TimeoutSettings

private val ALLOW_LABEL = mapOf(TimeoutSettings.Allow.NONE to "Nothing", TimeoutSettings.Allow.EMERGENCY to "Emergency calls", TimeoutSettings.Allow.PHONE to "Phone", TimeoutSettings.Allow.ALWAYS to "Phone and Always apps")
private val ALLOW_HINT = mapOf(
    TimeoutSettings.Allow.NONE to "Nothing can be opened, not even an emergency call from this screen. A call that comes in can still be answered.",
    TimeoutSettings.Allow.EMERGENCY to "A button for emergency calls, and nothing else.",
    TimeoutSettings.Allow.PHONE to "Emergency calls and the Phone app.",
    TimeoutSettings.Allow.ALWAYS to "Emergency calls, the Phone app and the apps set to Always.",
)
private val WARNINGS = listOf(0, 1, 5, 10)
private const val DEFAULT_MESSAGE = "This device is in a timeout."
private const val INTRO = "A locked screen over the whole device, started from a User's page."

private fun warning(minutes: Int) = if (minutes == 0) "None" else "$minutes min"
private fun warnOptions(value: Int) = (WARNINGS + value).distinct().sorted()

@Composable
private fun Message(value: String, placeholder: String, hint: String, enabled: Boolean, note: String?, onChange: (String) -> Unit) {
    ValueSetting("Message", hint, note = note, icon = Icons.Filled.Chat) {}
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.take(200)) }, enabled = enabled, placeholder = { Text(placeholder) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** What a timeout does, in the shared policy. */
@Composable
internal fun SharedTimeout(value: TimeoutSettings, enabled: Boolean, note: String?, onChange: (TimeoutSettings) -> Unit) {
    val allow = value.allow ?: TimeoutSettings.Allow.NONE
    val warn = value.warnMinutes ?: 0
    SettingTile {
        ChoiceSetting(
            "Still usable", "$INTRO ${ALLOW_HINT.getValue(allow)}", TimeoutSettings.Allow.entries.map { ChoiceOption(it, ALLOW_LABEL.getValue(it), enabled) },
            allow, { onChange(value.copy(allow = it)) }, note = note, icon = Icons.Filled.Phone,
        )
    }
    SettingTile {
        ChoiceSetting(
            "Warning first", if (warn == 0) "It locks at once." else "The device says it is about to lock, $warn min ahead.",
            warnOptions(warn).map { ChoiceOption(it, warning(it), enabled) }, warn, { onChange(value.copy(warnMinutes = it)) }, note = note, icon = Icons.Filled.LockClock,
        )
    }
    SettingTile { Message(value.message.orEmpty(), DEFAULT_MESSAGE, "Shown on the locked screen.", enabled, note) { onChange(value.copy(message = it)) } }
}

/** A User's own choices: each follows the shared policy on Default. */
@Composable
internal fun UserTimeout(value: TimeoutSettings, shared: TimeoutSettings?, enabled: Boolean, note: String?, onChange: (TimeoutSettings) -> Unit) {
    val sharedAllow = shared?.allow ?: TimeoutSettings.Allow.NONE
    val sharedWarn = shared?.warnMinutes ?: 0
    SettingTile {
        // "" stands for Default: a Choice with a null value lights nothing.
        ChoiceSetting(
            "Still usable", "$INTRO ${ALLOW_HINT.getValue(value.allow ?: sharedAllow)}",
            listOf(ChoiceOption("", "Default ${ALLOW_LABEL.getValue(sharedAllow)}", enabled)) + TimeoutSettings.Allow.entries.map { ChoiceOption(it.value, ALLOW_LABEL.getValue(it), enabled) },
            value.allow?.value.orEmpty(), { picked -> onChange(value.copy(allow = TimeoutSettings.Allow.entries.firstOrNull { it.value == picked })) }, note = note, icon = Icons.Filled.Phone,
        )
    }
    SettingTile {
        // -1 stands for Default: a Choice with a null value lights nothing.
        ChoiceSetting(
            "Warning first", "How long the device says it is about to lock.",
            listOf(ChoiceOption(-1, "Default ${warning(sharedWarn)}", enabled)) + warnOptions(value.warnMinutes ?: 0).map { ChoiceOption(it, warning(it), enabled) },
            value.warnMinutes ?: -1, { onChange(value.copy(warnMinutes = it.takeIf { m -> m >= 0 })) }, note = note, icon = Icons.Filled.LockClock,
        )
    }
    SettingTile {
        Message(value.message.orEmpty(), shared?.message?.ifEmpty { null } ?: DEFAULT_MESSAGE, "Shown on the locked screen. Left empty, it is the shared one.", enabled, note) {
            onChange(value.copy(message = it.ifEmpty { null }))
        }
    }
}
