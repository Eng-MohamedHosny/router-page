package io.github.engmohamedhosny.routerpage.ui.screens.settings

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.cos

/*
 * The About badge: `BoardIcons.RouterApp` drawn part by part, so that its two signals can light up
 * one after the other.
 */

/** The same paths as `BoardIcons.RouterApp`, in its 24-unit box. */
private const val OUTER_ARC = "M5 9a10 10 0 0 1 14 0"
private const val INNER_ARC = "M8 12a6 6 0 0 1 8 0"
private const val BODY = "M6 15h12a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-2a2 2 0 0 1 2-2z"

internal const val SIGNAL_CYCLE_MS = 2400

/** A moment of the loop at which everything is lit: where it starts, and where a burst ends. */
internal const val SIGNAL_LIT_MS = 1200f

internal const val SIGNAL_DIM = 0.15f
private const val BURST_MS = 600

private const val RISE_MS = 450f
private const val OUTER_AFTER_MS = 350f
private const val FALL_AT_MS = 1750f
private const val FALL_MS = 450f

/** The arc next to the router, which lights first. [ms] is the time in the loop. */
internal fun innerArcAlpha(ms: Float): Float = arcAlpha(ms, riseAt = 0f)

internal fun outerArcAlpha(ms: Float): Float = arcAlpha(ms, riseAt = OUTER_AFTER_MS)

private fun arcAlpha(ms: Float, riseAt: Float): Float {
    val t = ms % SIGNAL_CYCLE_MS
    val level = when {
        t < riseAt -> 0f
        t < riseAt + RISE_MS -> Motion.Decelerate.transform((t - riseAt) / RISE_MS)
        t < FALL_AT_MS -> 1f
        t < FALL_AT_MS + FALL_MS -> 1f - Motion.Accelerate.transform((t - FALL_AT_MS) / FALL_MS)
        else -> 0f
    }
    return SIGNAL_DIM + (1f - SIGNAL_DIM) * level
}

/** The status light on the body: one slow blink per loop. */
internal fun statusDotAlpha(ms: Float): Float {
    val t = ms % SIGNAL_CYCLE_MS
    val level = when {
        t < 1500f -> 1f
        t < 1650f -> 1f - (t - 1500f) / 150f
        t < 2250f -> 0f
        else -> (t - 2250f) / 150f
    }
    return 0.2f + 0.8f * level
}

/** Both arcs pulse twice over [progress] 0..1, ending lit. */
internal fun burstAlpha(progress: Float): Float {
    val level = (0.5 - 0.5 * cos(3 * PI * progress)).toFloat()
    return SIGNAL_DIM + (1f - SIGNAL_DIM) * level
}

/**
 * The router with its signals looping. A tap on [modifier]'s area replays a quick burst. With the
 * system's animations off, everything is lit and still.
 */
@Composable
internal fun SignalBadge(color: Color, modifier: Modifier = Modifier) {
    val still = rememberReducedMotion()
    var taps by remember { mutableIntStateOf(0) }
    // read only while drawing, so a frame redraws without recomposing
    var clock by remember { mutableFloatStateOf(SIGNAL_LIT_MS) }
    var burst by remember { mutableFloatStateOf(-1f) }

    if (!still) {
        LaunchedEffect(taps) {
            clock = SIGNAL_LIT_MS
            if (taps > 0) {
                animate(0f, 1f, animationSpec = tween(BURST_MS, easing = LinearEasing)) { value, _ -> burst = value }
            }
            burst = -1f
            animate(
                SIGNAL_LIT_MS,
                SIGNAL_LIT_MS + SIGNAL_CYCLE_MS,
                animationSpec = infiniteRepeatable(tween(SIGNAL_CYCLE_MS, easing = LinearEasing)),
            ) { value, _ -> clock = value }
        }
    }

    val outer = remember { PathParser().parsePathString(OUTER_ARC).toPath() }
    val inner = remember { PathParser().parsePathString(INNER_ARC).toPath() }
    val body = remember { PathParser().parsePathString(BODY).toPath() }

    Box(
        modifier = modifier.pointerInput(Unit) { detectTapGestures(onTap = { taps++ }) },
        contentAlignment = Alignment.Center,
    ) {
        // a layer of its own: a frame of the badge does not redraw the card around it
        Canvas(Modifier.size(46.dp).graphicsLayer()) {
            val bursting = burst >= 0f
            val outerAlpha = if (still) 1f else if (bursting) burstAlpha(burst) else outerArcAlpha(clock)
            val innerAlpha = if (still) 1f else if (bursting) burstAlpha(burst) else innerArcAlpha(clock)
            val dotAlpha = if (still) 1f else statusDotAlpha(clock)
            val stroke = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            scale(size.width / 24f, pivot = Offset.Zero) {
                drawPath(outer, color, alpha = outerAlpha, style = stroke)
                drawPath(inner, color, alpha = innerAlpha, style = stroke)
                drawPath(body, color, style = stroke)
                drawCircle(color, radius = 1.1f, center = Offset(16.5f, 18f), alpha = dotAlpha)
            }
        }
    }
}
