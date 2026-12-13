package me.sandstorm.ruthless.admin.logs

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import me.sandstorm.ruthless.admin.ui.Blob
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.fadingEdges
import me.sandstorm.ruthless.admin.ui.rememberTurn
import me.sandstorm.ruthless.admin.ui.springPress

private val Pretty = Json { prettyPrint = true }

/** The data of an entry as indented JSON, for the detail sheet. */
fun prettyData(data: JsonObject): String = Pretty.encodeToString(JsonObject.serializer(), data)

private val OuterCorner = 28.dp
private val InnerCorner = 6.dp

/**
 * One entry of the list, a card with the event's badge. A phone gets event and time on top, the sentence in bigger type, then who;
 * a tablet gets one line with columns for time, who, event and sentence, like the panel's table. [first] and [last] round the
 * ends of a day's connected list; the corners between entries are small, and they spring when an entry arrives above or below.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LogEntryRow(
    entry: LogRow,
    described: Described,
    userName: String?,
    zone: ZoneId,
    wide: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bad = described.tone == EventTone.Bad
    val scheme = MaterialTheme.colorScheme
    val look = remember(entry.type, described.tone) { eventLook(entry.type, described.tone) }
    val time = clockTime(entry.ts, zone)
    val who = "${userName ?: "?"} · ${entry.deviceName}"
    val muted = if (bad) scheme.onErrorContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant
    val labelColor = if (bad) scheme.onErrorContainer else look.kind.accent()
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().springPress(interaction, 0.985f),
        shape = animatedGroupShape(first, last),
        color = if (bad) scheme.errorContainer else scheme.surfaceContainerHigh,
        contentColor = if (bad) scheme.onErrorContainer else scheme.onSurface,
    ) {
        if (wide) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                EventBadge(look, size = 48.dp)
                Text(time, style = MaterialTheme.typography.labelLarge, color = muted, modifier = Modifier.width(72.dp))
                Text(who, style = MaterialTheme.typography.labelLarge, color = muted, modifier = Modifier.width(144.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(described.label, style = MaterialTheme.typography.labelLargeEmphasized, color = labelColor, modifier = Modifier.width(152.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(described.summary, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        } else {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                EventBadge(look, size = 52.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(described.label, style = MaterialTheme.typography.labelLargeEmphasized, color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(12.dp))
                        Text(time, style = MaterialTheme.typography.labelMedium, color = muted)
                    }
                    if (described.summary.isNotBlank()) {
                        Text(described.summary, style = MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    }
                    Text(who, style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The corners of the entry at [index] of [count] in one day: round at the ends of the group, small between entries. */
fun groupShape(index: Int, count: Int): RoundedCornerShape = cornerShape(index == 0, index == count - 1, OuterCorner, InnerCorner)

private fun cornerShape(first: Boolean, last: Boolean, outer: androidx.compose.ui.unit.Dp, inner: androidx.compose.ui.unit.Dp): RoundedCornerShape {
    val top = if (first) outer else inner
    val bottom = if (last) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** [groupShape] whose corners spring between round and small when the entry gains or loses a neighbour. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun animatedGroupShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.Dp>()
    val top by animateDpAsState(if (first) OuterCorner else InnerCorner, spec, label = "top")
    val bottom by animateDpAsState(if (last) OuterCorner else InnerCorner, spec, label = "bottom")
    // A spring can overshoot below zero; a corner cannot.
    val t = top.coerceAtLeast(0.dp)
    val b = bottom.coerceAtLeast(0.dp)
    return RoundedCornerShape(topStart = t, topEnd = t, bottomStart = b, bottomEnd = b)
}

/** An entry in full: a big header with the badge, the sentence, who and when, and the raw `data` (what the panel's Raw toggle shows). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LogEntrySheet(entry: LogRow, described: Described, userName: String?, zone: ZoneId, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val look = remember(entry.type, described.tone) { eventLook(entry.type, described.tone) }
    // The sheet is all content, so it opens at its full height.
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp), containerColor = scheme.surfaceContainerLow) {
        val scroll = rememberScrollState()
        Column(Modifier.fadingEdges(scroll).verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val turn = rememberTurn(50)
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(look.kind.container())) {
                Blob(look.shape, 190.dp, look.kind.accent().copy(alpha = 0.14f), Alignment.TopEnd, 60.dp, (-60).dp, turn)
                Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    EventBadge(look, size = 80.dp, solid = true)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(described.label, style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, color = look.kind.onContainer())
                        Text(fullTime(entry.ts, zone), style = MaterialTheme.typography.labelLarge, color = look.kind.onContainer().copy(alpha = 0.8f))
                    }
                }
            }
            if (described.summary.isNotBlank()) {
                ExpressiveCard(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(24.dp)) {
                    Text(described.summary, style = MaterialTheme.typography.titleMedium)
                }
            }
            ExpressiveCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Fact("User", userName ?: "?")
                    Fact("Device", entry.deviceName)
                    Fact("Type", entry.type)
                    Fact("Entry", entry.seq.toString())
                }
            }
            if (entry.data.isNotEmpty()) {
                Text("Raw data", style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHighest) {
                    SelectionContainer {
                        Text(prettyData(entry.data), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}
