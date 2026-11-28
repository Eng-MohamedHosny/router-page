package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/** One `<path>` of a board SVG on its 24x24 viewBox; [stroke] null means filled. */
@Immutable
data class SvgLayer(val d: String, val stroke: Float?)

/** A board icon: the markup's paths, stroke widths and line join. */
@Immutable
data class SvgGlyph(
    val layers: List<SvgLayer>,
    val join: StrokeJoin = StrokeJoin.Miter,
    /** Points somewhere, so it flips in right-to-left layouts. */
    val directional: Boolean = false,
)

private fun glyph(d: String, stroke: Float?, join: StrokeJoin = StrokeJoin.Miter, directional: Boolean = false) =
    SvgGlyph(listOf(SvgLayer(d, stroke)), join, directional)

private fun round(d: String, stroke: Float, directional: Boolean = false) =
    glyph(d, stroke, StrokeJoin.Round, directional)

/** Every icon the part-A boards draw, with the paths copied from their markup. */
object BoardGlyphs {
    private const val SHIELD = "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"

    val Shield24 = glyph(SHIELD, 2.4f)
    val Shield22 = glyph(SHIELD, 2.2f)

    /** Three filled dots, vertical (the ⋮ button) and horizontal (a router tile's ⋯). */
    val MoreVertical = glyph(
        "M12 3.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 1 1 0-3.4z" +
            "M12 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 1 1 0-3.4z" +
            "M12 17.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 1 1 0-3.4z",
        null,
    )
    val MoreHorizontal = glyph(
        "M5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 1 1 0-3.4z" +
            "M12 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 1 1 0-3.4z" +
            "M19 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 1 1 0-3.4z",
        null,
    )
    val Back = round("M15 18l-6-6 6-6", 2f, directional = true)
    val ArrowRight = round("M5 12h14M13 6l6 6-6 6", 2.2f, directional = true)
    val Chevron = round("M9 6l6 6-6 6", 2.4f, directional = true)
    val ArrowUp = round("M12 19V5M6 11l6-6 6 6", 2.4f)
    val Clock = round("M12 3a9 9 0 1 1 0 18a9 9 0 1 1 0-18zM12 7v5l3 2", 2.4f)
    val Close13 = glyph("M6 6l12 12M18 6L6 18", 2.4f)
    val Close22 = glyph("M6 6l12 12M18 6L6 18", 2.2f)
    val Plus = glyph("M12 5v14M5 12h14", 2.4f)
    val Search = glyph("M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14zM20 20l-3.5-3.5", 2f)
    val ZoomIn = glyph("M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14zM20 20l-3.5-3.5M8 11h6M11 8v6", 2.2f)
    val Reload = round("M20 12a8 8 0 1 1-2.34-5.66M20 4v5h-5", 2.4f)
    val Spinner26 = glyph("M21 12a9 9 0 1 1-6.2-8.6", 2.6f)
    val Spinner3 = glyph("M21 12a9 9 0 1 1-6.2-8.6", 3f)
    val Check = round("M5 12.5l4.5 4.5L19 7.5", 3f)
    val Info = round("M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 11v6M12 7.5h.01", 2.2f)

    /** The router glyph used in a tab card header and the My routers address pill. */
    val RouterSmall = glyph(
        "M5 13h14a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2z" +
            "M7 13V7M17 13V7M7 16.5h.01M11 16.5h.01",
        2f,
    )

    // router menu sheet (stroke 2, round)
    val MenuOpen = round("M5 12h14M13 6l6 6-6 6", 2f, directional = true)
    val MenuNewTab = round("M3 7h8l2 3h8v9H3zM3 7v12", 2f)
    val MenuCopy = round("M9 9h10v10H9zM5 15V5h10", 2f)
    val MenuCheck = round("M3 12h4l3-7 4 14 3-7h4", 2f)
    val MenuKey = round("M15 7a3 3 0 1 1 0 6 3 3 0 0 1 0-6zM12.5 11.5L4 20M7 17l2 2", 2f)
    val MenuEdit = round("M4 20h4L19 9l-4-4L4 16zM14 6l4 4", 2f)
    val MenuRemove = round("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13", 2f)

    val SavedSignIn = round("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0", 2.2f)
    val AsksSignIn = round(
        "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1 .9-1 1.7M12 17h.01",
        2.2f,
    )
    val Eye = round("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM12 9a3 3 0 1 1 0 6a3 3 0 1 1 0-6z", 2f)
    val Lock = round("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0", 2.2f)
    val Trash = round("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13", 2.2f)

    private const val MARK = "M5 9a10 10 0 0 1 14 0M8 12a6 6 0 0 1 8 0" +
        "M6 15h12a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-2a2 2 0 0 1 2-2z"

    /** The app mark (two Wi-Fi arcs over a router) as the splash concepts draw it. */
    fun appMark(stroke: Float): SvgGlyph = glyph(MARK, stroke)

    /** The app mark with its two LEDs, as the splash screen and launcher icon draw it. */
    val AppMarkWithLeds = SvgGlyph(listOf(SvgLayer(MARK, 2f), SvgLayer("M7.5 18h.01M10.5 18h.01", 2.4f)))
}

/** Draws a board SVG at [size] x [size]. */
@Composable
fun SvgIcon(
    glyph: SvgGlyph,
    size: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val paths = remember(glyph) {
        glyph.layers.map { PathParser().parsePathString(it.d).toPath() to it.stroke }
    }
    val mirrored = glyph.directional && LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size)) {
        val factor = this.size.width / 24f
        scale(factor, factor, pivot = Offset.Zero) {
            scale(if (mirrored) -1f else 1f, 1f, pivot = Offset(12f, 12f)) {
                paths.forEach { (path, stroke) ->
                    drawPath(
                        path = path,
                        color = color,
                        style = if (stroke == null) {
                            Fill
                        } else {
                            Stroke(width = stroke, cap = StrokeCap.Round, join = glyph.join)
                        },
                    )
                }
            }
        }
    }
}
