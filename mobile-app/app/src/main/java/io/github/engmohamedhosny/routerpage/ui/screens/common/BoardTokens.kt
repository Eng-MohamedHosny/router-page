package io.github.engmohamedhosny.routerpage.ui.screens.common

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.Router3DModel
import io.github.engmohamedhosny.routerpage.ui.components.findRouterImage
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/**
 * Mobile design-handoff board tokens (`TK` in `docs/mobile/design-handoff/project/` boards)
 * that extend [io.github.engmohamedhosny.routerpage.ui.theme.RpPalette] without modifying
 * `ui/theme`.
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
 * A router picture as the hero, onboarding, error and saved sign-in screens take it: a 3D router
 * ([Rezus], [We], [Antennas]), or a picture of the desktop catalog.
 */
class RouterArtId private constructor(
    val id: String,
    @DrawableRes val drawableRes: Int,
    val title: String,
    /** The catalog picture; null for a 3D router. */
    val image: RouterImage? = null,
    /** The 3D router; null for a picture. */
    val model: Router3DModel? = null,
) {
    val is3dHero: Boolean get() = model != null

    override fun toString(): String = "RouterArtId($id)"

    companion object {
        private fun of3d(model: Router3DModel) = RouterArtId(model.id, model.twin, model.title, model = model)

        val Rezus = of3d(Router3DModel.Rezus)
        val We = of3d(Router3DModel.We)
        val Antennas = of3d(Router3DModel.Antennas)
        private val models = listOf(Rezus, We, Antennas)
        private val pictures = RouterImage.entries.map { RouterArtId(it.id, it.res, it.title, image = it) }

        fun of(image: RouterImage): RouterArtId = pictures[image.ordinal]

        val White2c = of(RouterImage.White2c)
        val SetA3 = of(RouterImage.SetA3)
        /** The desktop retired black3c for its twin. */
        val Black3c = of(RouterImage.Black3e)
        val SetA6 = of(RouterImage.SetA6)
        val SetB1 = of(RouterImage.SetB1)
        val Graphite3 = of(RouterImage.Graphite3)
        val Slate2 = of(RouterImage.Slate2)

        val Front2 = of(RouterImage.Front2)
        val Icon1 = of(RouterImage.Icon1)

        val entries: List<RouterArtId> = models + pictures

        /** The art stored as [stored], or null when there is none by that name. */
        fun find(stored: String?): RouterArtId? =
            models.firstOrNull { it.id == stored } ?: findRouterImage(stored)?.let(::of)
    }
}
