package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ExSegment
import me.sandstorm.ruthless.admin.ui.ExSegmentedGroup
import me.sandstorm.ruthless.admin.ui.ExSoftTextField
import me.sandstorm.ruthless.admin.ui.ExSwitch
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.controlColor
import me.sandstorm.ruthless.admin.ui.denyColors
import me.sandstorm.ruthless.admin.ui.okColors
import me.sandstorm.ruthless.admin.ui.DockText

// The small controls the policy editor is made of. Material 3 Expressive, drawn from MaterialTheme.colorScheme (and the
// panel's Allow green, see ui/ExPolicy.kt).

/** The tone of the group the setting sits in, for its badge. */
val LocalSettingTone = compositionLocalOf { Tone.Primary }

/** A setting's icon on a shape, in the color of its group. */
@Composable
fun SettingBadge(icon: ImageVector, seed: String, modifier: Modifier = Modifier, tone: Tone = LocalSettingTone.current) {
    ShapeBadge(seed, tone, modifier, size = 44.dp) {
        Icon(
            icon, null, Modifier.size(24.dp),
            tint = when (tone) {
                Tone.Primary -> MaterialTheme.colorScheme.onPrimaryContainer
                Tone.Secondary -> MaterialTheme.colorScheme.onSecondaryContainer
                Tone.Tertiary -> MaterialTheme.colorScheme.onTertiaryContainer
                Tone.Neutral -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/**
 * The head of a setting: its badge (when it has an [icon]), its name and [end] in one row, and what it does under them
 * across the whole width.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingHead(title: String, hint: String?, icon: ImageVector?, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon != null) SettingBadge(icon, title)
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            end()
        }
        if (!hint.isNullOrEmpty()) DockText(hint, MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SettingNote(note: String) = Text(note, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)

/** A setting with an on/off switch beside its text. [note] says why it is unavailable, when it is. */
@Composable
fun SwitchRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, note: String? = null, icon: ImageVector? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingHead(
            label, hint, icon,
            Modifier.selectable(selected = checked, enabled = enabled, role = Role.Switch, onClick = { onChange(!checked) }),
        ) { ExSwitch(checked = checked, onCheckedChange = null, enabled = enabled) }
        if (note != null && !enabled) SettingNote(note)
    }
}

/** A setting whose choice is a [Choice] under its text. */
@Composable
fun <T> ChoiceSetting(label: String, hint: String?, options: List<ChoiceOption<T>>, value: T?, onChange: (T) -> Unit, modifier: Modifier = Modifier, note: String? = null, icon: ImageVector? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingHead(label, hint, icon)
        Choice(options, value, onChange, description = label)
        if (note != null && options.any { !it.enabled }) SettingNote(note)
    }
}

/** A setting with a [control] beside its text (a time, a number). */
@Composable
fun ValueSetting(label: String, hint: String?, modifier: Modifier = Modifier, note: String? = null, icon: ImageVector? = null, control: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingHead(label, hint, icon) { control() }
        if (note != null) SettingNote(note)
    }
}

/** What an access option means, which tints it while it is selected, as the panel's segmented buttons are. */
enum class LevelTone { Allow, Block, Always }

/** One option of a [Choice]. [label] may wrap to two lines ("Default Allow"). */
data class ChoiceOption<T>(val value: T, val label: String, val enabled: Boolean = true, val tone: LevelTone? = null)

/**
 * A connected button group like the panel's `Segmented`: one lit option. Allow lights green, Block red and Always in the
 * tertiary color. With [value] null no option is lit (the bulk row when the apps differ).
 */
@Composable
fun <T> Choice(options: List<ChoiceOption<T>>, value: T?, onChange: (T) -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val ok = okColors()
    val deny = denyColors()
    ExSegmentedGroup(
        options.map { o ->
            when (o.tone) {
                LevelTone.Allow -> ExSegment(o.value, o.label, o.enabled, ok.container, ok.onContainer)
                LevelTone.Block -> ExSegment(o.value, o.label, o.enabled, deny.container, deny.onContainer)
                LevelTone.Always -> ExSegment(o.value, o.label, o.enabled, scheme.tertiaryContainer, scheme.onTertiaryContainer)
                null -> ExSegment(o.value, o.label, o.enabled)
            }
        },
        value, onChange, modifier, description,
    )
}

/** A time of day button ("HH:mm") that opens the time picker. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TimeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    ExTonalButton(onClick = { open = true }, enabled = enabled, modifier = modifier.semantics { contentDescription = "$label, $value" }) {
        Icon(Icons.Filled.Schedule, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    if (open) {
        val parts = value.split(':')
        val state = rememberTimePickerState(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1)?.toIntOrNull() ?: 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label, style = MaterialTheme.typography.headlineSmallEmphasized) },
            text = { Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { TimePicker(state) } },
            confirmButton = { ExTonalButton(onClick = { open = false; onChange("%02d:%02d".format(state.hour, state.minute)) }) { Text("OK") } },
            dismissButton = { ExTextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

/**
 * A whole number field that clamps to [min]..[max] as it is typed, like the panel's number inputs. It may be empty while being
 * edited; the value then stays the last good one.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NumberField(label: String, value: Int, onChange: (Int) -> Unit, min: Int, max: Int, modifier: Modifier = Modifier, enabled: Boolean = true, suffix: String? = null, width: Dp = 112.dp) {
    var text by remember { mutableStateOf(value.toString()) }
    // Follow outside changes (Discard, a reload), but not the value this field just wrote.
    LaunchedEffect(value) { if (text.toIntOrNull() != value) text = value.toString() }
    ExSoftTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(5)
            text = digits
            digits.toIntOrNull()?.let { n -> onChange(n.coerceIn(min, max)).also { if (n > max || n < min) text = n.coerceIn(min, max).toString() } }
        },
        suffix = suffix,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.titleLargeEmphasized.copy(textAlign = TextAlign.End),
        container = controlColor(),
        modifier = modifier.width(width).semantics { contentDescription = label },
    )
}

/**
 * The offline PIN's field: hidden at rest, its digits shown while it is focused, as in the panel. Only digits, at most 8.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PinField(digits: String, onChange: (String) -> Unit, invalid: Boolean, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    ExSoftTextField(
        value = digits,
        onValueChange = { onChange(it.filter { c -> c.isDigit() }.take(8)) },
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "PIN" },
        placeholder = "••••",
        isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = if (focused) VisualTransformation.None else PasswordVisualTransformation(),
        textStyle = MaterialTheme.typography.headlineMediumEmphasized.copy(textAlign = TextAlign.Center),
        interactionSource = interaction,
        container = controlColor(),
    )
}

/** The Expressive slider with a value in percent: a thick two-part track with a gap either side of a tall thin handle. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PercentSlider(label: String, value: Int, onChange: (Int) -> Unit, max: Int, modifier: Modifier = Modifier, enabled: Boolean = true, step: Int = 5) {
    val interaction = remember { MutableInteractionSource() }
    val latest = rememberUpdatedState(value)
    val change = rememberUpdatedState(onChange)
    // A slider state holds its own value, so it is rebuilt when the range changes (the headphone cap's range is the media cap) and follows outside changes.
    key(max) {
        val slider = rememberSliderState(value.toFloat().coerceIn(0f, max.toFloat()), if (max % step == 0) (max / step - 1).coerceAtLeast(0) else 0, 0f..max.toFloat().coerceAtLeast(1f))
        LaunchedEffect(value) { if (slider.value != value.toFloat()) slider.value = value.toFloat().coerceIn(0f, max.toFloat()) }
        Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Slider(
                state = slider,
                onValueChange = { v ->
                    slider.value = v
                    val n = (Math.round(v / step) * step).coerceIn(0, max)
                    if (n != latest.value) change.value(n)
                },
                enabled = enabled,
                interactionSource = interaction,
                modifier = Modifier.weight(1f).semantics { contentDescription = label; stateDescription = "$value%" },
                thumb = { SliderDefaults.Thumb(interactionSource = interaction, enabled = enabled, thumbSize = DpSize(4.dp, 52.dp)) },
                track = { SliderDefaults.Track(sliderState = it, enabled = enabled, modifier = Modifier.heightIn(min = 32.dp)) },
            )
            Text("$value%", style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 68.dp), textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        }
    }
}
