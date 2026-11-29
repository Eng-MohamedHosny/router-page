package io.github.engmohamedhosny.routerpage.ui.components.motion

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Shared motion of the app. Everything here is built on Compose animations, which follow the
 * system's animator duration scale: with it at 0 (reduced motion) every change is instant.
 */

object Motion {
    /** The standard decelerate curve: things arriving. */
    val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

    /** The standard accelerate curve: things leaving. */
    val Accelerate: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** Between two places that both stay: the tab switcher. */
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    const val SHEET_IN = 280
    const val SHEET_OUT = 220
    const val TABS = 300
    const val DIALOG_IN = 200
    const val DIALOG_OUT = 150
    const val MENU = 150
    const val SCREEN = 220
    const val SWIPE_OUT = 180
}

/**
 * True when the system's animations are off ("Remove animations"), for looping decoration that has
 * to hold still, fully drawn, instead of only running instantly.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** What last was not null, so that it can still be drawn while it leaves. */
internal class Kept<T : Any>(var value: T?)

/** No touch gets through to what is leaving. */
fun Modifier.blockInput(block: Boolean): Modifier = if (!block) {
    this
} else {
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

/**
 * Shows [content] for [value], and keeps showing the last one while it leaves. What is already
 * there at the first composition is simply there; what comes later animates in.
 */
@Composable
fun <T : Any> Presence(
    value: T?,
    enter: EnterTransition,
    exit: ExitTransition,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.(T) -> Unit,
) {
    val kept = remember { Kept(value) }
    if (value != null) kept.value = value
    AnimatedVisibility(visible = value != null, modifier = modifier, enter = enter, exit = exit) {
        // once it is gone it is not held on to (a sheet's state may carry what was typed)
        DisposableEffect(kept) { onDispose { kept.value = null } }
        val shown = kept.value
        if (shown != null) {
            Box(Modifier.blockInput(value == null), propagateMinConstraints = true) {
                this@AnimatedVisibility.content(shown)
            }
        }
    }
}

/** A dialog: the scrim fades while [dialogCard] scales and fades. */
@Composable
fun <T : Any> DialogPresence(
    value: T?,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.(T) -> Unit,
) = Presence(
    value = value,
    enter = fadeIn(tween(Motion.DIALOG_IN, easing = Motion.Decelerate)),
    exit = fadeOut(tween(Motion.DIALOG_OUT, easing = Motion.Accelerate)),
    modifier = modifier,
    content = content,
)

/** The card of a [DialogPresence]. */
@Composable
fun AnimatedVisibilityScope.dialogCard(): Modifier = Modifier.animateEnterExit(
    enter = scaleIn(tween(Motion.DIALOG_IN, easing = Motion.Decelerate), initialScale = 0.9f),
    exit = scaleOut(tween(Motion.DIALOG_OUT, easing = Motion.Accelerate), targetScale = 0.95f),
)

/**
 * Whatever replaces the content under another [key] fades in, rising by [rise]. The first content
 * is shown as it is, and so is any change for which [animate] is false.
 */
@Composable
fun Modifier.enterOnChange(key: Any?, rise: Dp = 14.dp, animate: Boolean = true): Modifier {
    val first = remember { booleanArrayOf(true) }
    val progress = remember(key) {
        Animatable(if (first[0] || !animate) 1f else 0f).also { first[0] = false }
    }
    LaunchedEffect(progress) {
        if (progress.value < 1f) progress.animateTo(1f, tween(Motion.SCREEN, easing = Motion.Decelerate))
    }
    return graphicsLayer {
        val p = progress.value
        if (p < 1f) {
            alpha = 0.2f + 0.8f * p
            translationY = (1f - p) * rise.toPx()
        }
    }
}
