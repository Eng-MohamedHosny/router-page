package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import kotlin.math.roundToInt

/*
 * The desktop's light animations (public/css/ui.css and drawn.css) as pure functions of time in
 * seconds. As in CSS, the easing applies between each pair of keyframes.
 */

private val Ease = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** Where [seconds] falls in a cycle of [period] seconds that starts at [delay], 0..1. */
private fun phase(seconds: Float, period: Float, delay: Float = 0f): Float {
    val p = ((seconds - delay) / period) % 1f
    return if (p < 0f) p + 1f else p
}

/** [stops] are (position 0..1, value), in order, from 0 to 1. */
private fun keyframes(p: Float, easing: Easing, vararg stops: Pair<Float, Float>): Float {
    for (i in 1 until stops.size) {
        val (end, to) = stops[i]
        if (p <= end) {
            val (start, from) = stops[i - 1]
            return from + (to - from) * easing.transform(((p - start) / (end - start)).coerceIn(0f, 1f))
        }
    }
    return stops.last().second
}

/** CSS `steps(1)`: the value of the last stop reached. */
private fun stepped(p: Float, vararg stops: Pair<Float, Float>): Float = stops.last { it.first <= p }.second

/**
 * One light: [glow] is the opacity of the lit halo, [cover] of the dot that paints the picture's
 * lit LED dark.
 */
data class LedState(val glow: Float, val cover: Float)

/** Light number [index] of a picture with [pattern], [seconds] after it appeared. */
fun ledState(pattern: LedPattern, index: Int, seconds: Float): LedState = when (pattern) {
    LedPattern.Boot -> {
        val p = phase(seconds, 7f, index * 0.38f)
        LedState(
            glow = keyframes(p, Ease, 0f to 0f, 0.06f to 0f, 0.10f to 1f, 0.14f to 0.55f, 0.84f to 0.55f, 0.88f to 0f, 1f to 0f),
            cover = keyframes(p, Ease, 0f to 1f, 0.06f to 1f, 0.12f to 0f, 0.84f to 0f, 0.90f to 1f, 1f to 1f),
        )
    }

    LedPattern.Chase -> LedState(
        glow = keyframes(phase(seconds, 1.9f, index * 0.16f), Ease, 0f to 0f, 0.08f to 1f, 0.30f to 0f, 1f to 0f),
        cover = 0.55f,
    )

    LedPattern.Traffic -> {
        val p = phase(seconds, 0.8f + index * 0.23f)
        LedState(
            glow = stepped(p, 0f to 0.9f, 0.35f to 0.25f, 0.55f to 0.8f, 0.70f to 0.15f, 0.85f to 0.7f),
            cover = stepped(p, 0f to 0f, 0.35f to 0.6f, 0.55f to 0f, 0.70f to 0.8f, 0.85f to 0f),
        )
    }
}

/** The still "on" state: reduced motion and low-RAM phones (the desktop's low-resource rules). */
fun restingLedState(pattern: LedPattern): LedState =
    LedState(glow = 0.55f, cover = if (pattern == LedPattern.Chase) 0.55f else 0f)

/** Step-lit lights (the loading checklist): [step] of 8 done, out of [count] lights. */
fun stepLedState(index: Int, count: Int, step: Int): LedState =
    if (index < (step.coerceIn(0, 8) / 8f * count).roundToInt()) LedState(0.85f, 0f) else LedState(0f, 1f)

/** The gaming light bar's opacity. */
fun barOpacity(seconds: Float): Float =
    keyframes(phase(seconds, 3.2f), EaseInOut, 0f to 0.35f, 0.5f to 1f, 1f to 0.35f)

/** The glow behind the Wi-Fi sign. */
fun wifiGlowOpacity(seconds: Float): Float =
    keyframes(phase(seconds, 2.6f), EaseInOut, 0f to 0.25f, 0.5f to 0.9f, 1f to 0.25f)

/** A growing ring: its scale and opacity. */
data class Ring(val scale: Float, val opacity: Float)

/** Wi-Fi ring [which] (0 or 1; the second starts 1.3 s later), or null before it has started. */
fun wifiRing(which: Int, seconds: Float): Ring? {
    val delay = which * 1.3f
    if (seconds < delay) return null
    val e = EaseOut.transform(phase(seconds, 2.6f, delay))
    return Ring(scale = 0.3f + 1.3f * e, opacity = 0.9f * (1f - e))
}

/*
 * The drawn routers (drawn.css). Null seconds is the still picture: everything lit, nothing moved.
 */

/** Both drawn routers float up to 8 view-box units and back. */
fun bobOffset(seconds: Float?): Float =
    if (seconds == null) 0f else keyframes(phase(seconds, 3.2f), EaseInOut, 0f to 0f, 0.5f to -8f, 1f to 0f)

/** The floor shadow shrinks as the router floats up: scale and opacity. */
fun floorShadow(seconds: Float?): Ring {
    if (seconds == null) return Ring(1f, 1f)
    val p = phase(seconds, 3.2f)
    return Ring(
        scale = keyframes(p, EaseInOut, 0f to 1f, 0.5f to 0.9f, 1f to 1f),
        opacity = keyframes(p, EaseInOut, 0f to 1f, 0.5f to 0.75f, 1f to 1f),
    )
}

/** Front panel: how lit status icon [index] is, 0..1. */
fun frontIconLit(index: Int, seconds: Float?): Float =
    if (seconds == null) {
        1f
    } else {
        keyframes(phase(seconds, 4.8f, index * 0.35f), Ease, 0f to 0f, 0.08f to 0f, 0.14f to 1f, 0.82f to 1f, 0.90f to 0f, 1f to 0f)
    }

/** Front panel: the antennas' angle in degrees; the right one mirrors the left. */
fun frontAntennaDegrees(left: Boolean, seconds: Float?): Float {
    if (seconds == null) return 0f
    val degrees = keyframes(phase(seconds, 3.6f), EaseInOut, 0f to -3f, 0.5f to 1f, 1f to -3f)
    return if (left) degrees else -degrees
}

/** Front panel: radio wave [index] (0..2), or null when it does not show. */
fun frontWave(index: Int, seconds: Float?): Ring? {
    val delay = index * 0.8f
    if (seconds == null || seconds < delay) return null
    val e = EaseOut.transform(phase(seconds, 2.4f, delay))
    return Ring(scale = 0.4f + 2.8f * e, opacity = 0.9f * (1f - e))
}

/** App icon: opacity of Wi-Fi part [index] (-1 is the dot, 0..2 the arcs). */
fun appWifiOpacity(index: Int, seconds: Float?): Float =
    if (seconds == null) {
        1f
    } else {
        keyframes(phase(seconds, 2.4f, index * 0.3f + 0.3f), Ease, 0f to 0.18f, 0.10f to 0.18f, 0.25f to 1f, 0.80f to 1f, 1f to 0.18f)
    }

/** App icon: opacity of front LED [index] (0..7). */
fun appLedOpacity(index: Int, seconds: Float?): Float =
    if (seconds == null) 1f else stepped(phase(seconds, 1.6f, index * 0.2f), 0f to 1f, 0.5f to 0.25f)

/** App icon: the blue halo's opacity. */
fun appHaloOpacity(seconds: Float?): Float =
    if (seconds == null) 0.35f else keyframes(phase(seconds, 3f), EaseInOut, 0f to 0.25f, 0.5f to 0.5f, 1f to 0.25f)

/** App icon: both antennas' sway in degrees. */
fun appAntennaDegrees(seconds: Float?): Float =
    if (seconds == null) 0f else keyframes(phase(seconds, 4f), EaseInOut, 0f to -2f, 0.5f to 2f, 1f to -2f)

/**
 * The clock every animated picture runs on, in seconds: a common multiple of the 7, 1.9, 3.2 and
 * 2.6 s cycles, so that the restart (every 7.7 hours) does not show.
 */
internal const val ART_LOOP_SECONDS = 27_664

internal val ArtClockEasing: Easing = LinearEasing
