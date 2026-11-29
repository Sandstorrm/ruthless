package me.sandstorm.ruthless.admin.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** `system`, `light` or `dark`; kept by [Appearance] and changed in Settings > Appearance. */
enum class ThemeMode { System, Light, Dark }

/** The one place the theme choice is stored, so Settings can change it and the theme can read it. */
object Appearance {
    private const val KEY = "theme_mode"
    fun get(context: Context): ThemeMode =
        runCatching { ThemeMode.valueOf(context.getSharedPreferences("admin_ui", Context.MODE_PRIVATE).getString(KEY, null) ?: "") }.getOrDefault(ThemeMode.System)

    fun set(context: Context, mode: ThemeMode) {
        context.getSharedPreferences("admin_ui", Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
    }
}

/**
 * The Admin app's Material 3 Expressive theme: expressive shapes and spring motion, with the colors taken from the
 * wallpaper (Android 12+, always here since the minimum is Android 16). Pass [mode] to force light or dark.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AdminTheme(mode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    // The status and navigation bar icons follow the app's theme, which can differ from the phone's (Settings > Appearance).
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { window ->
            val controller = window.insetsController ?: return@SideEffect
            val bars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller.setSystemBarsAppearance(if (dark) 0 else bars, bars)
        }
    }
    MaterialExpressiveTheme(
        colorScheme = if (dark) dynamicDarkColorScheme(context).calmed() else dynamicLightColorScheme(context),
        motionScheme = MotionScheme.expressive(),
        shapes = androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10.dp), small = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), large = androidx.compose.foundation.shape.RoundedCornerShape(32.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(44.dp),
        ),
        content = content,
    )
}

/**
 * Some wallpaper palettes (seen on One UI) give a pale tertiary container in dark mode, which glares as a large block. Such a
 * one is mixed into the surface, and its text takes the pale color instead.
 */
private fun ColorScheme.calmed(): ColorScheme =
    if (tertiaryContainer.luminance() < 0.4f) this
    else copy(tertiaryContainer = lerp(surface, tertiaryContainer, 0.28f), onTertiaryContainer = tertiaryContainer)
