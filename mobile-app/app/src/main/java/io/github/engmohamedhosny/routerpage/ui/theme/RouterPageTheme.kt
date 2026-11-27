package io.github.engmohamedhosny.routerpage.ui.theme

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * Light / Dark / Match-system mode selector (design-brief.md §Style & §Settings).
 */
enum class ThemeMode {
    Light,
    Dark,
    System,
}

/**
 * Palette choice matching desktop: Sky (light Sky + dark Graphite, default), Midnight, Violet.
 */
enum class ThemeOption(val id: String, val theme: RpTheme) {
    Sky(SkyTheme.id, SkyTheme),
    Midnight(MidnightTheme.id, MidnightTheme),
    Violet(VioletTheme.id, VioletTheme);

    companion object {
        fun fromId(id: String): ThemeOption = entries.firstOrNull { it.id == id } ?: Sky
    }
}

val LocalRpPalette = staticCompositionLocalOf<RpPalette> { RpThemes.default.light }
val LocalRpThemeIsDark = staticCompositionLocalOf { false }
val LocalRpLowRam = staticCompositionLocalOf { false }
val LocalRpShapes = staticCompositionLocalOf { DefaultRpShapes }

/**
 * Convenience accessors for the active Router Page theme values.
 */
object RouterPageTheme {
    val palette: RpPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalRpPalette.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalRpThemeIsDark.current

    val isLowRam: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalRpLowRam.current

    val shapes: RpShapes
        @Composable
        @ReadOnlyComposable
        get() = LocalRpShapes.current
}

/**
 * Maps an [RpPalette] to a Material 3 [ColorScheme] so Material components blend seamlessly with
 * custom Router Page glass surfaces.
 */
fun RpPalette.toMaterialColorScheme(isDark: Boolean): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = soft,
        onPrimaryContainer = accent,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = soft,
        onSecondaryContainer = fg,
        tertiary = ok,
        onTertiary = onAccent,
        tertiaryContainer = okSoft,
        onTertiaryContainer = ok,
        background = bg,
        onBackground = fg,
        surface = dialog,
        onSurface = fg,
        surfaceVariant = chip,
        onSurfaceVariant = muted,
        surfaceContainerLowest = bg,
        surfaceContainerLow = dialog,
        surfaceContainer = dialog,
        surfaceContainerHigh = dialog,
        surfaceContainerHighest = field,
        outline = divider,
        outlineVariant = glassLine,
        error = bad,
        onError = onAccent,
        errorContainer = badSoft,
        onErrorContainer = bad,
        scrim = scrim,
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = soft,
        onPrimaryContainer = accent,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = soft,
        onSecondaryContainer = fg,
        tertiary = ok,
        onTertiary = onAccent,
        tertiaryContainer = okSoft,
        onTertiaryContainer = ok,
        background = bg,
        onBackground = fg,
        surface = dialog,
        onSurface = fg,
        surfaceVariant = chip,
        onSurfaceVariant = muted,
        surfaceContainerLowest = bg,
        surfaceContainerLow = dialog,
        surfaceContainer = dialog,
        surfaceContainerHigh = dialog,
        surfaceContainerHighest = field,
        outline = divider,
        outlineVariant = glassLine,
        error = bad,
        onError = onAccent,
        errorContainer = badSoft,
        onErrorContainer = bad,
        scrim = scrim,
    )
}

internal fun detectLowRamDevice(context: Context): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return am?.isLowRamDevice == true
}

/**
 * Root theme for Router Page Android.
 *
 * - Default theme is [SkyTheme] (Sky light / Graphite dark); [MidnightTheme] and [VioletTheme]
 *   are selectable options.
 * - Supports [ThemeMode.Light], [ThemeMode.Dark], and [ThemeMode.System].
 * - Exposes the full 33-token [RpPalette] through [LocalRpPalette] and maps a Material 3
 *   [ColorScheme] from it.
 * - Automatically checks [ActivityManager.isLowRamDevice] (overridable via [isLowRamOverride]
 *   for previews and tests) so [io.github.engmohamedhosny.routerpage.ui.components.GlassSurface]
 *   and [io.github.engmohamedhosny.routerpage.ui.components.GlassBackground] switch to the solid
 *   `dialog` fallback on low-RAM Android Go phones.
 * - RTL-safe: inherits platform [androidx.compose.ui.platform.LocalLayoutDirection] without
 *   overriding it.
 */
@Composable
fun RouterPageTheme(
    theme: RpTheme = RpThemes.default,
    mode: ThemeMode = ThemeMode.System,
    isLowRamOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (mode) {
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
        ThemeMode.System -> systemDark
    }
    val palette = if (isDark) theme.dark else theme.light
    val colorScheme = remember(palette, isDark) { palette.toMaterialColorScheme(isDark) }
    val context = LocalContext.current
    val isLowRam = isLowRamOverride ?: remember(context) { detectLowRamDevice(context) }

    CompositionLocalProvider(
        LocalRpPalette provides palette,
        LocalRpThemeIsDark provides isDark,
        LocalRpLowRam provides isLowRam,
        LocalRpShapes provides DefaultRpShapes,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RouterPageTypography,
            shapes = RouterPageMaterialShapes,
            content = content,
        )
    }
}
