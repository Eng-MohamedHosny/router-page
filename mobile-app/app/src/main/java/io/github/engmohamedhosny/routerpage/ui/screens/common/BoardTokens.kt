package io.github.engmohamedhosny.routerpage.ui.screens.common

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/**
 * Mobile design-handoff board tokens (`TK` in `docs/mobile/design-handoff/project/` boards)
 * that extend [io.github.engmohamedhosny.routerpage.ui.theme.RpPalette] without modifying
 * `ui/theme` or `ui/components`.
 *
 * Light values match Sky light (English rows); dark values match Graphite dark (Arabic rows).
 */
@Immutable
data class BoardColors(
    val btnBg: Color,
    val btnFg: Color,
    val btnBorder: Color?,
    val chipStrong: Color,
    val pillBg: Color,
    val pillLine: Color,
    val pillShadow: Color,
    val quickBg: Color,
    val quickFg: Color,
    val quickIcon: Color,
    val quickBorder: Color?,
    val tabCountBorderWidth: Dp,
    val tabCountLine: Color,
    val tabCountBg: Color,
    val tabCountFg: Color,
    val dialogSolid: Color,
    val dangerBg: Color,
    val dangerBorder: Color,
)

@Composable
@ReadOnlyComposable
fun rememberBoardColors(): BoardColors {
    val palette = RouterPageTheme.palette
    val isDark = RouterPageTheme.isDark
    return if (isDark) {
        BoardColors(
            btnBg = palette.glass, // rgba(255,255,255,.05)
            btnFg = palette.accent, // #5CC6FF
            btnBorder = palette.glassLine, // rgba(255,255,255,.10)
            chipStrong = palette.glassLine, // rgba(255,255,255,.10)
            pillBg = palette.glass, // rgba(255,255,255,.05)
            pillLine = palette.glassLine, // rgba(255,255,255,.10)
            pillShadow = Color.Transparent,
            quickBg = palette.glass, // rgba(255,255,255,.05)
            quickFg = palette.accent, // #5CC6FF
            quickIcon = palette.accent, // #5CC6FF
            quickBorder = palette.glassLine, // rgba(255,255,255,.10)
            tabCountBorderWidth = 1.dp,
            tabCountLine = Color(0x33FFFFFF), // rgba(255,255,255,.20)
            tabCountBg = Color(0x12FFFFFF), // rgba(255,255,255,.07)
            tabCountFg = palette.fg, // #E9EDF2
            dialogSolid = palette.dialog.copy(alpha = 1f), // #1A1D23
            dangerBg = palette.glass, // rgba(255,255,255,.05)
            dangerBorder = palette.glassLine, // rgba(255,255,255,.10)
        )
    } else {
        BoardColors(
            btnBg = palette.accent, // #0A7CC2
            btnFg = palette.onAccent, // #FFFFFF
            btnBorder = null,
            chipStrong = palette.field, // rgba(255,255,255,.85)
            pillBg = palette.iconBg, // rgba(255,255,255,.80)
            pillLine = Color(0x1C0F1B2A), // rgba(15,27,42,.11)
            pillShadow = Color(0x0F0F1B2A), // rgba(15,27,42,.06)
            quickBg = palette.soft, // rgba(10,124,194,.10)
            quickFg = palette.fg, // #0F1B2A
            quickIcon = palette.accent, // #0A7CC2
            quickBorder = null,
            tabCountBorderWidth = 1.5.dp,
            tabCountLine = palette.accent, // #0A7CC2
            tabCountBg = palette.soft, // rgba(10,124,194,.10)
            tabCountFg = palette.accent, // #0A7CC2
            dialogSolid = palette.dialog.copy(alpha = 1f), // #FFFFFF
            dangerBg = Color(0xFFFCEBED),
            dangerBorder = Color(0x38D33A4C), // rgba(211,58,76,.22)
        )
    }
}

/**
 * Router hardware artwork bundled from `docs/mobile/design-handoff/assets/` with a `b_` prefix
 * for part B (to be deduped with part A on integration).
 */
enum class RouterArtId(
    val id: String,
    @DrawableRes val drawableRes: Int,
    val is3dHero: Boolean = false,
) {
    Rezus("rezus", R.drawable.b_router_rezus, is3dHero = true),
    White2c("white2c", R.drawable.b_router_white2c),
    SetA3("setA3", R.drawable.b_router_seta3),
    Black3c("black3c", R.drawable.b_router_black3c),
    SetA6("setA6", R.drawable.b_router_seta6),
    SetB1("setB1", R.drawable.b_router_setb1),
    Graphite3("graphite3", R.drawable.b_router_graphite3),
    Slate2("slate2", R.drawable.b_router_slate2),
}
