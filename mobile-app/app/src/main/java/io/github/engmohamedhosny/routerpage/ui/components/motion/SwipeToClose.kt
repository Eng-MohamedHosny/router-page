package io.github.engmohamedhosny.routerpage.ui.components.motion

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.sign

/**
 * Whether a released card is dismissed, as Chrome does: a fling decides by whether it goes on the
 * way the card was dragged, otherwise the card must be [DISMISS_FRACTION] of its width away.
 */
fun swipeDismisses(offset: Float, velocity: Float, width: Float, flingThreshold: Float): Boolean = when {
    width <= 0f || offset == 0f -> false
    abs(velocity) > flingThreshold -> sign(velocity) == sign(offset)
    else -> abs(offset) > width * DISMISS_FRACTION
}

private const val DISMISS_FRACTION = 0.45f
private val SwipeFling = 700.dp

private class Swipe {
    var offset by mutableFloatStateOf(0f)
}

/**
 * A card that follows a horizontal drag and flies off to [onDismiss]. [key] names the card: its
 * offset is never carried over to another one.
 */
@Composable
fun Modifier.swipeToClose(key: Any, onDismiss: () -> Unit): Modifier {
    val swipe = remember(key) { Swipe() }
    val dismiss = rememberUpdatedState(onDismiss)
    val flingPx = with(LocalDensity.current) { SwipeFling.toPx() }
    val screen = LocalWindowInfo.current.containerSize.width
    val width = remember(key) { IntArray(1) }
    val state = rememberDraggableState { delta -> swipe.offset += delta }
    // the card in the finger passes over its neighbour
    val moved by remember(key) { derivedStateOf { swipe.offset != 0f } }
    return this
        .zIndex(if (moved) 1f else 0f)
        .graphicsLayer {
            width[0] = size.width.toInt()
            translationX = swipe.offset
            val gone = if (size.width > 0f) (abs(swipe.offset) / size.width).coerceAtMost(1f) else 0f
            alpha = 1f - 0.7f * gone
        }
        .draggable(
            state = state,
            orientation = Orientation.Horizontal,
            onDragStopped = { velocity ->
                if (swipeDismisses(swipe.offset, velocity, width[0].toFloat(), flingPx)) {
                    val away = sign(swipe.offset) * screen.coerceAtLeast(width[0] * 3)
                    animate(swipe.offset, away, animationSpec = tween(Motion.SWIPE_OUT, easing = Motion.Accelerate)) { x, _ ->
                        swipe.offset = x
                    }
                    dismiss.value()
                } else {
                    animate(
                        swipe.offset,
                        0f,
                        initialVelocity = velocity,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                    ) { x, _ -> swipe.offset = x }
                }
            },
        )
}
