package io.github.engmohamedhosny.routerpage.ui.components

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Primitives for building the mobile boards (docs/mobile/design-handoff/project) with their own
 * numbers: 1 board px = 1 dp, font px = sp.
 */

/** Colours the boards' `renderVals()` add on top of the 33 desktop tokens in [RouterPageTheme.palette]. */
@Immutable
data class BoardColors(
    /** `btn` / `btnFg` / `btnRing`: solid accent in light, quiet glass with accent text in dark. */
    val btn: Color,
    val btnFg: Color,
    val btnRing: Color,
    val dangerBg: Color,
    val dangerRing: Color,
    /** The address pill. */
    val pill: Color,
    val pillLine: Color,
    val pillShadow: Color,
    val warnBg: Color,
    val warnLine: Color,
    /** `addBg` / `addFg` / `addLine`: "+ Add" on My routers and "+" in the tab switcher. */
    val addBg: Color,
    val addFg: Color,
    val addLine: Color,
)

@Composable
@ReadOnlyComposable
fun boardColors(): BoardColors {
    val p = RouterPageTheme.palette
    return if (RouterPageTheme.isDark) {
        BoardColors(
            btn = Color(0x0DFFFFFF),
            btnFg = p.accent,
            btnRing = Color(0x1AFFFFFF),
            dangerBg = Color(0x0DFFFFFF),
            dangerRing = Color(0x1AFFFFFF),
            pill = Color(0x0DFFFFFF),
            pillLine = Color(0x1AFFFFFF),
            pillShadow = Color.Transparent,
            warnBg = Color(0xFF26201A),
            warnLine = Color(0x38FFB547),
            addBg = p.glass,
            addFg = p.accent,
            addLine = p.glassLine,
        )
    } else {
        BoardColors(
            btn = p.accent,
            btnFg = p.onAccent,
            btnRing = Color.Transparent,
            dangerBg = Color(0xFFFCEBED),
            dangerRing = Color(0x38D33A4C),
            pill = Color(0xCCFFFFFF),
            pillLine = Color(0x1C0F1B2A),
            pillShadow = Color(0x0F0F1B2A),
            warnBg = Color(0xFFFBF0DD),
            warnLine = Color(0x38B86E00),
            addBg = p.accent,
            addFg = p.onAccent,
            addLine = Color.Transparent,
        )
    }
}

/** `glass` fill, or the opaque `dialog` fallback on low-RAM phones. */
@Composable
@ReadOnlyComposable
fun glassFill(): Color = if (RouterPageTheme.isLowRam) RouterPageTheme.palette.dialog else RouterPageTheme.palette.glass

/** `chip` fill, or the opaque `dialog` fallback on low-RAM phones. */
@Composable
@ReadOnlyComposable
fun chipFill(): Color = if (RouterPageTheme.isLowRam) RouterPageTheme.palette.dialog else RouterPageTheme.palette.chip

/** A card's soft shadow colour; none on low-RAM phones, where blurred shadows cost too much. */
@Composable
@ReadOnlyComposable
fun cardShadowColor(): Color =
    if (RouterPageTheme.isLowRam) Color.Transparent else RouterPageTheme.palette.cardShadow

/**
 * A board text style. Nothing is inherited from the Material typography: [line] is the CSS
 * `line-height` multiplier (0 = `normal`), [tracking] the CSS `letter-spacing` in em.
 */
fun rpStyle(
    size: Float,
    weight: FontWeight = FontWeight.Normal,
    color: Color = Color.Unspecified,
    tracking: Float = 0f,
    line: Float = 0f,
    align: TextAlign = TextAlign.Unspecified,
    ltr: Boolean = false,
): TextStyle = TextStyle(
    fontFamily = PlusJakartaSans,
    fontWeight = weight,
    fontSize = size.sp,
    color = color,
    letterSpacing = if (tracking == 0f) TextUnit.Unspecified else tracking.em,
    lineHeight = if (line == 0f) TextUnit.Unspecified else (size * line).sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    textAlign = align,
    textDirection = if (ltr) TextDirection.Ltr else TextDirection.Content,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    // unhinted, sub-pixel advances: the widths the boards were drawn with, so lines wrap alike
    textMotion = TextMotion.Animated,
)

/** Plus Jakarta Sans' own line height: (ascender 1038 + descender 222) / 1000. */
private const val NATURAL_LINE = 1.26f

/**
 * For a heading whose CSS `line-height` is below the font's own: Compose keeps the first and last
 * line at full height, CSS does not. Pass the same [size] and [line] as to [rpStyle].
 */
fun Modifier.tightLines(size: Float, line: Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val extra = ((NATURAL_LINE - line).coerceAtLeast(0f) * size).sp.toPx()
    layout(placeable.width, (placeable.height - extra).roundToInt()) {
        placeable.place(0, -(extra / 2f).roundToInt())
    }
}

val Regular = FontWeight.Normal
val Medium = FontWeight.Medium
val SemiBold = FontWeight.SemiBold
val Bold = FontWeight.Bold
val ExtraBold = FontWeight.ExtraBold

/**
 * CSS `box-shadow: x y blur color` for [shape]. Like CSS it is painted outside the shape only, so it
 * never darkens a translucent glass fill. Below API 28 the hardware canvas can't blur, so there is
 * no shadow there.
 */
fun Modifier.cssShadow(
    color: Color,
    blur: Dp,
    offsetY: Dp = 0.dp,
    shape: Shape = RectangleShape,
): Modifier = if (color.alpha == 0f) {
    this
} else {
    drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        // CSS blur radius B is a gaussian with sigma B/2; BlurMaskFilter(r) has sigma 0.57735r+0.5.
        val sigma = blur.toPx() / 2f
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            if (sigma > 0.5f) maskFilter = BlurMaskFilter((sigma - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL)
        }
        val dy = offsetY.toPx()
        onDrawBehind {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return@onDrawBehind
            clipPath(path, ClipOp.Difference) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.save()
                    canvas.nativeCanvas.translate(0f, dy)
                    canvas.nativeCanvas.drawPath(path.asAndroidPath(), paint)
                    canvas.nativeCanvas.restore()
                }
            }
        }
    }
}

/** CSS `margin-inline-end: -[extra]`: the content runs past the parent's end padding. */
fun Modifier.bleedEnd(extra: Dp): Modifier = layout { measurable, constraints ->
    val add = extra.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.maxWidth + add, maxWidth = constraints.maxWidth + add),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(0, 0) }
}

/**
 * One of the boards' soft background circles: `width/height: [diameter]; top: [top];
 * inset-inline-start|end: [inset]; filter: blur([blur])`.
 */
@Immutable
data class BlobSpec(
    val diameter: Dp,
    val top: Dp,
    val inset: Dp,
    val atEnd: Boolean,
    val blur: Dp,
    val color: Color,
)

/** The pair every phone frame uses; only blobA's `top` differs between boards. */
@Composable
@ReadOnlyComposable
fun screenBlobs(blobATop: Dp): List<BlobSpec> {
    val p = RouterPageTheme.palette
    return listOf(
        BlobSpec(380.dp, blobATop, (-170).dp, atEnd = false, blur = 70.dp, color = p.blobA),
        BlobSpec(340.dp, (-90).dp, (-150).dp, atEnd = true, blur = 80.dp, color = p.blobB),
    )
}

/** The page `bg` with the board's blurred circles (omitted on low-RAM phones). */
@Composable
fun BoardBackground(
    modifier: Modifier = Modifier,
    blobs: List<BlobSpec>,
    content: @Composable BoxScope.() -> Unit,
) {
    val bg = RouterPageTheme.palette.bg
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val lowRam = RouterPageTheme.isLowRam
    Box(modifier = modifier.background(bg).clipToBounds()) {
        if (!lowRam) {
            val profiles = remember(blobs) {
                blobs.map { blurredDiskProfile(it.diameter.value / 2f, it.blur.value) }
            }
            Canvas(Modifier.matchParentSize()) {
                blobs.forEachIndexed { index, blob ->
                    val r = blob.diameter.toPx() / 2f
                    val startSide = blob.atEnd == rtl
                    val x = if (startSide) blob.inset.toPx() + r else size.width - blob.inset.toPx() - r
                    drawBlurredDisk(Offset(x, blob.top.toPx() + r), r, blob.blur.toPx(), blob.color, profiles[index])
                }
            }
        }
        content()
    }
}

private const val BLOB_STOPS = 24

/** Draws a disk of [radius] as CSS `filter: blur(sigma)` would, using a radial gradient. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBlurredDisk(
    center: Offset,
    radius: Float,
    sigma: Float,
    color: Color,
    profile: FloatArray,
) {
    val extent = radius + 3f * sigma
    val stops = Array(profile.size) { i ->
        (i / (profile.size - 1f)) to color.copy(alpha = color.alpha * profile[i])
    }
    drawCircle(
        brush = Brush.radialGradient(colorStops = stops, center = center, radius = extent),
        radius = extent,
        center = center,
    )
}

/**
 * Intensity of a unit disk (radius [r]) convolved with a gaussian ([sigma]), sampled from the
 * centre to r + 3 sigma. 1-D integral across the disk's chords.
 */
fun blurredDiskProfile(r: Float, sigma: Float): FloatArray {
    val extent = r + 3f * sigma
    val steps = 96
    val dx = 2f * r / steps
    return FloatArray(BLOB_STOPS) { i ->
        if (i == BLOB_STOPS - 1) return@FloatArray 0f
        val distance = extent * i / (BLOB_STOPS - 1)
        var sum = 0.0
        for (k in 0 until steps) {
            val x = -r + (k + 0.5f) * dx
            val half = sqrt((r * r - x * x).coerceAtLeast(0f))
            val g = (x - distance) / sigma
            val density = exp(-0.5 * g * g) / (sigma * 2.5066283)
            sum += density * erf(half / (sigma * 1.4142135)) * dx
        }
        sum.toFloat().coerceIn(0f, 1f)
    }
}

private fun erf(x: Double): Double {
    // Abramowitz & Stegun 7.1.26, x >= 0
    val t = 1.0 / (1.0 + 0.3275911 * x)
    val poly = t * (0.254829592 + t * (-0.284496736 + t * (1.421413741 + t * (-1.453152027 + t * 1.061405429))))
    return 1.0 - poly * exp(-x * x)
}
