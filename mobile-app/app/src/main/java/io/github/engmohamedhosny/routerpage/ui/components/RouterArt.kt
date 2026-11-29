package io.github.engmohamedhosny.routerpage.ui.components

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import kotlin.math.max
import kotlin.math.min

/** Fixes every picture's lights at this many seconds, for screenshots. Null (normal): they run. */
val LocalRouterArtSeconds = staticCompositionLocalOf<Float?> { null }

/**
 * A router picture with its lights, as the desktop app draws them. It fits itself into the size
 * [modifier] gives it, which must be a fixed one.
 *
 * The lights hold still, lit, when [animate] is false, when the system's animations are off and on
 * low-RAM phones.
 *
 * @param step lights step by step (0..8 done) instead of running the picture's pattern
 */
@Composable
fun RouterArt(
    art: RouterImage,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null,
    animate: Boolean = true,
    step: Int? = null,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val reduced = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val lowRam = RouterPageTheme.isLowRam
    val fixed = LocalRouterArtSeconds.current
    val moving = art.hasLights && animate && step == null && fixed == null && !reduced && !lowRam
    // read only while drawing, so a running picture redraws without recomposing
    val clock = if (moving) rememberArtClock() else null
    val seconds: () -> Float? = { clock?.value ?: fixed.takeIf { animate && !reduced && !lowRam } }

    val described = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics { this.contentDescription = contentDescription }
    }
    // a layer of its own: a frame of one picture does not redraw what is around it
    val layered = if (moving) described.graphicsLayer() else described
    val drawn = art.drawn
    if (drawn != null) {
        val dark = RouterPageTheme.isDark
        val artwork = remember { DrawnArtwork() }
        Spacer(
            layered.drawWithCache {
                onDrawBehind { drawDrawnRouter(drawn, artwork, seconds(), dark, alpha, colorFilter) }
            },
        )
    } else {
        val painter = painterResource(art.res)
        Spacer(
            layered.drawWithCache {
                val box = fitted(art, size)
                val lights = art.leds.map { LedGeometry(it, box, 4.dp.toPx()) }
                onDrawBehind {
                    translate(box.left, box.top) {
                        with(painter) { draw(box.size, alpha = alpha, colorFilter = colorFilter) }
                    }
                    val now = seconds()
                    lights.forEachIndexed { index, light ->
                        drawLed(light, art.ledStateAt(index, now, step), alpha, colorFilter)
                    }
                    art.bar?.let { drawLightBar(it, box, if (now == null) 1f else barOpacity(now), alpha, colorFilter) }
                    art.wifi?.let { drawWifi(it, box, now, alpha, colorFilter) }
                }
            },
        )
    }
}

private fun RouterImage.ledStateAt(index: Int, seconds: Float?, step: Int?): LedState {
    val pattern = pattern ?: LedPattern.Boot
    return when {
        step != null -> stepLedState(index, leds.size, step)
        seconds == null -> restingLedState(pattern)
        else -> ledState(pattern, index, seconds)
    }
}

/** The one infinite transition of an animated picture. */
@Composable
private fun rememberArtClock(): State<Float> = rememberInfiniteTransition(label = "router-art").animateFloat(
    initialValue = 0f,
    targetValue = ART_LOOP_SECONDS.toFloat(),
    animationSpec = infiniteRepeatable(tween(ART_LOOP_SECONDS * 1000, easing = ArtClockEasing), RepeatMode.Restart),
    label = "router-art-seconds",
)

/** Where the picture lands: its own box, fitted into [into] and centred. */
private fun fitted(art: RouterImage, into: Size): Rect {
    val scale = min(into.width / art.width, into.height / art.height)
    val width = art.width * scale
    val height = art.height * scale
    val left = (into.width - width) / 2f
    val top = (into.height - height) / 2f
    return Rect(left, top, left + width, top + height)
}

private fun Rect.at(xPercent: Float, yPercent: Float) = Offset(left + width * xPercent / 100f, top + height * yPercent / 100f)

/** A light's size and brushes, made once per size of the picture. */
private class LedGeometry(led: Led, box: Rect, minimum: Float) {
    val centre = box.at(led.x, led.y)

    // the desktop's max(4px, size * 1.15); on thumbnails the floor shrinks with the picture
    private val diameter = max(min(minimum, box.width * 0.035f), led.size / 100f * box.width * 1.15f)
    val coverRadius = diameter * 0.65f
    val glowRadius = diameter * 2.3f
    val cover = Color(led.off)
    val glow: Brush = Color(led.on).let { on ->
        Brush.radialGradient(
            0f to on,
            0.22f to on.copy(alpha = 0.55f),
            0.7f to on.copy(alpha = 0f),
            center = centre,
            radius = glowRadius,
        )
    }
}

private fun DrawScope.drawLed(led: LedGeometry, state: LedState, alpha: Float, colorFilter: ColorFilter?) {
    if (state.cover > 0f) {
        drawCircle(led.cover, led.coverRadius, led.centre, alpha = state.cover * alpha, colorFilter = colorFilter)
    }
    if (state.glow > 0f) {
        drawCircle(
            led.glow,
            led.glowRadius,
            led.centre,
            alpha = state.glow * alpha,
            colorFilter = colorFilter,
            blendMode = BlendMode.Screen,
        )
    }
}

private fun DrawScope.drawLightBar(bar: LightBar, box: Rect, opacity: Float, alpha: Float, colorFilter: ColorFilter?) {
    val centre = box.at(bar.x, bar.y)
    val width = box.width * bar.width / 100f
    val height = box.height * 0.022f
    val a = opacity * alpha
    // the two drop shadows, as one soft ellipse
    val halo = width * 0.7f
    scale(scaleX = 1f, scaleY = height * 4f / halo, pivot = centre) {
        drawCircle(
            Brush.radialGradient(
                0f to Color(0xCC9FD8FF),
                0.5f to Color(0x665FB6FF),
                1f to Color(0x005FB6FF),
                center = centre,
                radius = halo,
            ),
            halo,
            centre,
            alpha = a,
            colorFilter = colorFilter,
            blendMode = BlendMode.Screen,
        )
    }
    drawRoundRect(
        Brush.horizontalGradient(
            0f to Color(0x00FFFFFF),
            0.2f to Color.White,
            0.5f to Color(0xFFDFF3FF),
            0.8f to Color.White,
            1f to Color(0x00FFFFFF),
            startX = centre.x - width / 2f,
            endX = centre.x + width / 2f,
        ),
        topLeft = Offset(centre.x - width / 2f, centre.y - height / 2f),
        size = Size(width, height),
        cornerRadius = CornerRadius(height / 2f),
        alpha = a,
        colorFilter = colorFilter,
        blendMode = BlendMode.Screen,
    )
}

private fun DrawScope.drawWifi(wifi: WifiGlow, box: Rect, seconds: Float?, alpha: Float, colorFilter: ColorFilter?) {
    val centre = box.at(wifi.x, wifi.y)
    val glow = box.width * 0.17f
    drawCircle(
        Brush.radialGradient(0f to Color(0xBFA0D7FF), 1f to Color(0x0050A0FF), center = centre, radius = glow),
        glow,
        centre,
        alpha = (if (seconds == null) 1f else wifiGlowOpacity(seconds)) * alpha,
        colorFilter = colorFilter,
        blendMode = BlendMode.Screen,
    )
    // still pictures have no rings, as with the desktop's animations off
    if (seconds == null) return
    val stroke = min(2.dp.toPx(), box.width * 0.012f)
    repeat(2) { which ->
        val ring = wifiRing(which, seconds) ?: return@repeat
        drawCircle(
            Color(0xE6BEE6FF),
            box.width * 0.15f * ring.scale,
            centre,
            alpha = ring.opacity * alpha,
            style = Stroke(stroke * ring.scale),
            colorFilter = colorFilter,
        )
    }
}
