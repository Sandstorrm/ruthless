package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** The commands of one Dock pairing code. An older Server sends no macOS command and no setup link. */
data class DockTexts(val run: String, val install: String, val macRun: String?, val link: String?)

private const val RUN_TEXT = "Runs the Dock from a folder called ruthless-dock in the current directory. Nothing is installed; stop it with Ctrl+C and delete the folder to remove it."
private const val INSTALL_TEXT = "Keeps the Dock in ~/.local/share/ruthless-dock and starts it on boot as a systemd service (asks for sudo). Needs systemd."
private const val MAC_TEXT = "Paste it into Terminal. It runs the Dock from a folder called ruthless-dock in the current directory, for as long as that window stays open. " +
    "Starting it on boot is only possible on Linux, so there is no Install here. The Linux command also works on a recent macOS."

/** Which system's command is showing, and whether it runs or installs. */
class DockChoice {
    var mac by mutableStateOf(false)
    var install by mutableStateOf(false)

    /** Only Linux can install it, so a Mac is always on Try it. */
    fun command(t: DockTexts): String = if (mac) t.macRun ?: t.run else if (install) t.install else t.run
}

@Composable
fun rememberDockChoice(): DockChoice = remember { DockChoice() }

/** The setup link for another computer, then a tab per system, Try it or Install, and the command itself. */
@Composable
fun DockCommands(t: DockTexts, choice: DockChoice) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        t.link?.let { link ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val on = MaterialTheme.colorScheme.onSecondaryContainer
                Text("Setting up another computer? Open this on it and press Copy,", style = MaterialTheme.typography.bodyMedium, color = on)
                SelectionContainer { Text(link, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, color = on) }
                Text("or run this in its terminal:", style = MaterialTheme.typography.bodyMedium, color = on)
                SelectionContainer { Text("curl -sL $link | sh", style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, color = on) }
                Text("Works once, until the code expires. On Linux, end it with sh -s install to start the Dock on boot.", style = MaterialTheme.typography.bodySmall, color = on)
            }
        }
        if (t.macRun != null) ExChoiceRow(listOf("Linux", "macOS"), if (choice.mac) 1 else 0, onSelect = { choice.mac = it == 1 })
        ViewSlide(if (choice.mac) 1 else 0) { system ->
            if (system == 0) ExChoiceRow(listOf("Try it", "Install"), if (choice.install) 1 else 0, onSelect = { choice.install = it == 1 })
            ViewSlide(if (choice.install) 1 else 0) { mode ->
                Text(if (system == 1) MAC_TEXT else if (mode == 1) INSTALL_TEXT else RUN_TEXT, style = MaterialTheme.typography.bodyMedium, color = muted)
                SelectionContainer {
                    Text(
                        choice.command(t),
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}
