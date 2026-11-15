package me.sandstorm.ruthless.admin.logs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private val Pretty = Json { prettyPrint = true }

/** The data of an entry as indented JSON, for the detail sheet. */
fun prettyData(data: JsonObject): String = Pretty.encodeToString(JsonObject.serializer(), data)

/** The colors of an event chip and of its row: a tamper sign (a "bad" event) is drawn in the error colors, as the panel does. */
@Composable
private fun chipColors(tone: EventTone, onBadRow: Boolean): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (tone) {
        EventTone.Bad -> if (onBadRow) c.error to c.onError else c.errorContainer to c.onErrorContainer
        EventTone.Info -> c.primaryContainer to c.onPrimaryContainer
        EventTone.Quiet -> c.surfaceContainerHighest to c.onSurfaceVariant
    }
}

/** The event's name in a pill, tinted by its tone. */
@Composable
fun EventChip(described: Described, modifier: Modifier = Modifier, onBadRow: Boolean = false) {
    val (bg, fg) = chipColors(described.tone, onBadRow)
    Surface(modifier, shape = CircleShape, color = bg, contentColor = fg) {
        Text(described.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/**
 * One entry of the list. A phone gets a card (event and time on top, who below, then the sentence); a tablet gets one line
 * with columns for time, who, event and sentence, like the panel's table. [shape] rounds the group of a day's entries.
 */
@Composable
fun LogEntryRow(
    entry: LogRow,
    described: Described,
    userName: String?,
    zone: ZoneId,
    wide: Boolean,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bad = described.tone == EventTone.Bad
    val scheme = MaterialTheme.colorScheme
    val time = clockTime(entry.ts, zone)
    val who = "${userName ?: "?"} · ${entry.deviceName}"
    Surface(
        modifier = modifier.fillMaxWidth().clickable(onClickLabel = "Show details", onClick = onClick),
        shape = shape,
        color = if (bad) scheme.errorContainer else scheme.surfaceContainer,
        contentColor = if (bad) scheme.onErrorContainer else scheme.onSurface,
    ) {
        if (wide) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                Text(time, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(76.dp))
                Text(who, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(160.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                EventChip(described, Modifier.width(172.dp), onBadRow = bad)
                Text(
                    described.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (bad) Color.Unspecified else scheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    EventChip(described, Modifier.weight(1f, fill = false), onBadRow = bad)
                    Spacer(Modifier.width(12.dp))
                    Text(time, style = MaterialTheme.typography.labelMedium, color = if (bad) Color.Unspecified else scheme.onSurfaceVariant)
                }
                Text(who, style = MaterialTheme.typography.bodySmall, color = if (bad) Color.Unspecified else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (described.summary.isNotBlank()) {
                    Text(described.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The corners of the entry at [index] of [count] in one day: round at the ends of the group, small between entries. */
@Composable
fun groupShape(index: Int, count: Int): Shape {
    val outer = 20.dp
    val inner = 4.dp
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner, topEnd = if (index == 0) outer else inner,
        bottomStart = if (index == count - 1) outer else inner, bottomEnd = if (index == count - 1) outer else inner,
    )
}

/** An entry in full: who, when, the sentence, and the raw `data` (what the panel's Raw toggle shows). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogEntrySheet(entry: LogRow, described: Described, userName: String?, zone: ZoneId, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EventChip(described)
            if (described.summary.isNotBlank()) Text(described.summary, style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Fact("User", userName ?: "?")
                Fact("Device", entry.deviceName)
                Fact("Time", fullTime(entry.ts, zone))
                Fact("Type", entry.type)
                Fact("Entry", entry.seq.toString())
            }
            if (entry.data.isNotEmpty()) {
                Text("Raw data", style = MaterialTheme.typography.titleSmall)
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    SelectionContainer {
                        Text(prettyData(entry.data), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(12.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
