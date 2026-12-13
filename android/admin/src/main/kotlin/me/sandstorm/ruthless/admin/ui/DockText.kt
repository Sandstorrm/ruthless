package me.sandstorm.ruthless.admin.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

/** Goes to Settings, Docks, where a Dock is added, from the popup given (if any). Provided by Root. */
val LocalOpenDocks = staticCompositionLocalOf<(Reopen?) -> Unit> { {} }

private val DOCK_WORD = Regex("\\bDock\\b")

/**
 * [text] with its first "Dock" as a link to where one is added: wherever the Dock is explained, it leads there.
 * [before] runs first, to close a sheet that is in the way.
 */
@Composable
fun DockText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, before: () -> Unit = {}) {
    val openDocks = LocalOpenDocks.current
    val here = LocalReturnHere.current
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val at = DOCK_WORD.find(text)?.range
    val linked = buildAnnotatedString {
        if (at == null) {
            append(text)
        } else {
            append(text.substring(0, at.first))
            withLink(LinkAnnotation.Clickable("dock", link) { before(); openDocks(here) }) { append("Dock") }
            append(text.substring(at.last + 1))
        }
    }
    Text(linked, modifier, style = style, color = color)
}
