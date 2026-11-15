package me.sandstorm.ruthless.admin.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import me.sandstorm.ruthless.admin.ui.Appearance
import me.sandstorm.ruthless.admin.ui.ThemeMode

/**
 * The theme choice as Compose state, so a change in Settings reaches the theme at once. [Appearance] stores it; this holds the
 * live value. `MainActivity` should wrap its content in `AdminTheme(rememberThemeMode())` instead of reading [Appearance] once.
 */
object ThemeChoice {
    private val state = mutableStateOf<ThemeMode?>(null)

    /** The mode in force. Reading it inside a composition makes that composition follow later changes. */
    fun current(context: Context): ThemeMode = state.value ?: Appearance.get(context)

    fun set(context: Context, mode: ThemeMode) {
        Appearance.set(context, mode)
        state.value = mode
    }
}

/** The theme mode to give `AdminTheme`; recomposes when Settings changes it. */
@Composable
fun rememberThemeMode(): ThemeMode = ThemeChoice.current(LocalContext.current)
