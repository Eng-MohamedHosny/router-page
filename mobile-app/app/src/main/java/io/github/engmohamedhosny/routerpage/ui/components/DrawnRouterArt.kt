package io.github.engmohamedhosny.routerpage.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.min
import kotlin.math.tan

/*
 * The desktop's two drawn routers (`svg:front`, `svg:app`), in the desktop's 600x420 view box,
 * cropped to what they cover. Their still twins are res/drawable/router_art_svg_*.xml.
 */

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

/** Paths and paint of one drawn picture, made once. */
internal class DrawnArtwork {
    val antennaLeft by lazy { path("M163 214 L159 64 a5 5 0 0 1 10 0 L177 214 z") }
    val antennaRight by lazy { path("M423 214 L431 64 a5 5 0 0 1 10 0 L437 214 z") }
    val top by lazy { path("M118 214 Q120 196 146 194 L454 194 Q480 196 482 214 L494 250 L106 250 z") }
    val body by lazy {
        path("M88 266 Q88 256 100 256 L500 256 Q512 256 512 266 L512 318 Q512 330 500 330 L100 330 Q88 330 88 318 z")
    }
    val foot by lazy { path("M100 330 L500 330 L494 340 L106 340 z") }

    /** Sixteen vents, each sheared about its own centre. */
    val vents by lazy {
        Path().apply {
            repeat(16) { i ->
                val x = 232f + 9.5f * i
                val shear = (tan(Math.toRadians((9.0 - 1.2 * i))) * 8.0).toFloat()
                moveTo(x - shear, 203f)
                lineTo(x + 4.5f - shear, 203f)
                lineTo(x + 4.5f + shear, 219f)
                lineTo(x + shear, 219f)
                close()
            }
        }
    }

    // status icons, each around its own origin
    val power by lazy { path("M0 -9v7 M-6.5 -5.5a9 9 0 1 0 13 0") }
    val globe by lazy { path("M-9 0h18M0 -9c4 3 4 15 0 18M0 -9c-4 3 -4 15 0 18") }
    val wlan by lazy { path("M-3 -6a7 7 0 0 1 0 12M1 -10a12 12 0 0 1 0 20") }
    val stand by lazy { path("M-5 9h10M0 5v4") }
    val lanLine by lazy { path("M346 309 H392 M418 309 H466") }

    val wifiArcs by lazy {
        listOf(
            path("M285.3 111.9 A16 16 0 0 1 314.7 111.9"),
            path("M266.9 104.3 A36 36 0 0 1 333.1 104.3"),
            path("M248.5 96.7 A56 56 0 0 1 351.5 96.7"),
        )
    }
    val tile by lazy {
        Path().apply { addRoundRect(RoundRect(140f, 20f, 460f, 340f, CornerRadius(72f))) }
    }

    val text by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
        }
    }
}

internal fun DrawScope.drawDrawnRouter(
    which: DrawnRouter,
    art: DrawnArtwork,
    seconds: Float?,
    dark: Boolean,
    alpha: Float,
    colorFilter: ColorFilter?,
) {
    val image = if (which == DrawnRouter.Front) RouterImage.SvgFront else RouterImage.SvgApp
    val cropLeft = if (which == DrawnRouter.Front) 80f else 136f
    val cropTop = if (which == DrawnRouter.Front) 36f else 8f
    val scale = min(size.width / image.width, size.height / image.height)
    withTransform({
        translate((size.width - image.width * scale) / 2f, (size.height - image.height * scale) / 2f)
        scale(scale, scale, Offset.Zero)
        translate(-cropLeft, -cropTop)
    }) {
        val ink = Ink(alpha, colorFilter)
        if (which == DrawnRouter.Front) front(art, ink, seconds, dark) else app(art, ink, seconds)
    }
}

/** The caller's fade and tint, applied to every shape. */
private class Ink(val alpha: Float, val filter: ColorFilter?)

private fun DrawScope.fill(ink: Ink, path: Path, brush: Brush) =
    drawPath(path, brush, alpha = ink.alpha, colorFilter = ink.filter)

private fun DrawScope.fill(ink: Ink, path: Path, color: Color, opacity: Float = 1f) =
    drawPath(path, color, alpha = opacity * ink.alpha, colorFilter = ink.filter)

private fun DrawScope.line(ink: Ink, path: Path, color: Color, width: Float, opacity: Float = 1f) =
    drawPath(
        path,
        color,
        alpha = opacity * ink.alpha,
        style = Stroke(width, cap = StrokeCap.Round),
        colorFilter = ink.filter,
    )

private fun DrawScope.box(
    ink: Ink,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    radius: Float,
    color: Color,
    opacity: Float = 1f,
) = drawRoundRect(
    color,
    Offset(x, y),
    Size(width, height),
    CornerRadius(radius),
    alpha = opacity * ink.alpha,
    colorFilter = ink.filter,
)

private fun DrawScope.dot(ink: Ink, x: Float, y: Float, radius: Float, color: Color, opacity: Float = 1f) =
    drawCircle(color, radius, Offset(x, y), alpha = opacity * ink.alpha, colorFilter = ink.filter)

/** A soft round light. */
private fun DrawScope.glow(ink: Ink, x: Float, y: Float, radius: Float, color: Color, opacity: Float) =
    drawCircle(
        Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(x, y), radius),
        radius,
        Offset(x, y),
        alpha = opacity * ink.alpha,
        colorFilter = ink.filter,
    )

private fun DrawScope.floorShadow(ink: Ink, y: Float, rx: Float, ry: Float, darkness: Float, seconds: Float?) {
    val shadow = floorShadow(seconds)
    val centre = Offset(300f, y)
    withTransform({ scale(shadow.scale, shadow.scale * ry / rx, centre) }) {
        glow(ink, centre.x, centre.y, rx, Color(0xFF0B1020), darkness * shadow.opacity)
    }
}

private fun DrawScope.front(art: DrawnArtwork, ink: Ink, seconds: Float?, dark: Boolean) {
    floorShadow(ink, 352f, 210f, 18f, 0.28f, seconds)
    val accent = if (dark) Color(0xFF5AA6FF) else Color(0xFF2F7BFF)
    withTransform({ translate(0f, bobOffset(seconds)) }) {
        for (x in floatArrayOf(170f, 430f)) {
            repeat(3) { i ->
                val wave = frontWave(i, seconds) ?: return@repeat
                drawCircle(
                    accent,
                    16f * wave.scale,
                    Offset(x, 62f),
                    alpha = wave.opacity * ink.alpha,
                    style = Stroke(2f * wave.scale),
                    colorFilter = ink.filter,
                )
            }
        }
        for (left in booleanArrayOf(true, false)) {
            val x = if (left) 159f else 423f
            val brush = Brush.horizontalGradient(
                0f to Color(0xFF15171C),
                0.45f to Color(0xFF3B3F48),
                1f to Color(0xFF111317),
                startX = x,
                endX = x + 18f,
            )
            withTransform({ rotate(frontAntennaDegrees(left, seconds), Offset(if (left) 170f else 430f, 214f)) }) {
                fill(ink, if (left) art.antennaLeft else art.antennaRight, brush)
            }
        }
        fill(ink, art.top, Brush.verticalGradient(listOf(Color(0xFF4A4F59), Color(0xFF1D2027)), 194f, 250f))
        if (dark) line(ink, art.top, Color(0xFF5B6170), 1f)
        fill(ink, art.vents, Color(0xFF0C0D10))
        box(ink, 104f, 248f, 392f, 10f, 4f, Color(0xFF0E1014))
        fill(
            ink,
            art.body,
            Brush.verticalGradient(
                0f to Color(0xFF3A3E47),
                0.5f to Color(0xFF22252C),
                1f to Color(0xFF101216),
                startY = 256f,
                endY = 330f,
            ),
        )
        box(ink, 88f, 260f, 424f, 2f, 0f, Color(0xFF5A606C), 0.55f)
        box(ink, 118f, 270f, 364f, 48f, 9f, Color(0xFF0A0B0E))
        drawRoundRect(
            Color(0xFF2C3039),
            Offset(118f, 270f),
            Size(364f, 48f),
            CornerRadius(9f),
            style = Stroke(1f),
            alpha = ink.alpha,
            colorFilter = ink.filter,
        )
        fill(ink, art.foot, Color(0xFF0B0C0F))
        statusIcons(art, ink, seconds)
    }
}

private fun DrawScope.statusIcons(art: DrawnArtwork, ink: Ink, seconds: Float?) {
    val unlit = Color(0xFF26323E)
    val lit = Color(0xFF38C6FF)

    fun icon(index: Int, x: Float, y: Float, label: String?, shape: DrawScope.(Color) -> Unit) {
        val level = frontIconLit(index, seconds)
        val color = lerp(unlit, lit, level)
        if (level > 0f) glow(ink, x, y, 17f, lit, 0.4f * level)
        withTransform({ translate(x, y) }) { shape(color) }
        if (label != null) label(art, ink, label, x, y + 21f, 8.5f, color)
    }

    icon(0, 156f, 289f, "POWER") { line(ink, art.power, it, 2f) }
    icon(1, 222f, 289f, "INTERNET") {
        drawCircle(it, 9f, Offset.Zero, alpha = ink.alpha, style = Stroke(2f), colorFilter = ink.filter)
        line(ink, art.globe, it, 2f)
    }
    icon(2, 284f, 289f, "WLAN") {
        line(ink, art.wlan, it, 2f)
        dot(ink, -6f, 0f, 1.6f, it)
    }
    repeat(4) { port ->
        icon(3 + port, 352f + 34f * port, 287f, null) {
            drawRoundRect(
                it,
                Offset(-10f, -8f),
                Size(20f, 13f),
                CornerRadius(1.5f),
                style = Stroke(1.8f),
                alpha = ink.alpha,
                colorFilter = ink.filter,
            )
            line(ink, art.stand, it, 1.8f)
            label(art, ink, "${port + 1}", 0f, 0.5f, 7f, it)
        }
    }
    val lan = lerp(unlit, lit, frontIconLit(7, seconds))
    line(ink, art.lanLine, lan, 1.2f)
    label(art, ink, "LAN", 405f, 312f, 8.5f, lan)
}

private fun DrawScope.label(art: DrawnArtwork, ink: Ink, text: String, x: Float, y: Float, size: Float, color: Color) {
    art.text.textSize = size
    art.text.color = color.copy(alpha = ink.alpha).toArgb()
    art.text.colorFilter = null
    drawIntoCanvas { it.nativeCanvas.drawText(text, x, y, art.text) }
}

private fun DrawScope.app(art: DrawnArtwork, ink: Ink, seconds: Float?) {
    floorShadow(ink, 366f, 150f, 16f, 0.3f, seconds)
    val white = Color.White
    withTransform({ translate(0f, bobOffset(seconds)) }) {
        fill(ink, art.tile, Brush.verticalGradient(listOf(Color(0xFF0A3AA8), Color(0xFF04185A)), 20f, 340f))
        clipPath(art.tile) {
            val halo = Color(0xFF2F7BFF)
            drawCircle(
                Brush.radialGradient(
                    0f to halo,
                    0.9f to halo,
                    1f to halo.copy(alpha = 0f),
                    center = Offset(300f, 250f),
                    radius = 128f,
                ),
                128f,
                Offset(300f, 250f),
                alpha = appHaloOpacity(seconds) * ink.alpha,
                colorFilter = ink.filter,
            )
        }
        art.wifiArcs.forEachIndexed { i, arc -> line(ink, arc, white, 13f, appWifiOpacity(i, seconds)) }
        dot(ink, 300f, 122f, 8f, white, appWifiOpacity(-1, seconds))
        for (left in booleanArrayOf(true, false)) {
            val x = if (left) 205f else 377f
            val pivot = Offset(if (left) 214f else 386f, 250f)
            withTransform({ rotate(appAntennaDegrees(seconds) + if (left) -9f else 9f, pivot) }) {
                drawRoundRect(
                    Brush.horizontalGradient(listOf(white, Color(0xFFCFD8E8)), x, x + 18f),
                    Offset(x, 92f),
                    Size(18f, 168f),
                    CornerRadius(9f),
                    alpha = ink.alpha,
                    colorFilter = ink.filter,
                )
            }
        }
        drawRoundRect(
            Brush.verticalGradient(listOf(white, Color(0xFFDFE6F2)), 230f, 286f),
            Offset(170f, 230f),
            Size(260f, 56f),
            CornerRadius(16f),
            alpha = ink.alpha,
            colorFilter = ink.filter,
        )
        box(ink, 176f, 232f, 248f, 10f, 5f, white, 0.8f)
        repeat(8) { i ->
            val x = 216f + 24f * i
            val on = appLedOpacity(i, seconds)
            dot(ink, x, 262f, 5f, Color(0xFFBFE3FF), on)
            glow(ink, x, 262f, 13f, Color(0xFF5FB6FF), 0.6f * on)
        }
        box(ink, 190f, 286f, 220f, 8f, 3f, Color(0xFF7FD0FF), 0.9f)
    }
}
