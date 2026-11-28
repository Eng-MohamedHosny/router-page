package io.github.engmohamedhosny.routerpage.ui.components.motion

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.components.Scrim
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Whether a released sheet goes away: a fling decides by its direction, otherwise the sheet goes
 * once less than [KEEP_FRACTION] of it is showing.
 *
 * @param openFraction 1 fully open, 0 gone
 * @param velocityDown pixels per second, positive towards closing
 */
fun sheetDismisses(openFraction: Float, velocityDown: Float, flingThreshold: Float): Boolean = when {
    velocityDown > flingThreshold -> true
    velocityDown < -flingThreshold -> false
    else -> openFraction < KEEP_FRACTION
}

private const val KEEP_FRACTION = 0.6f
private val FlingVelocity = 500.dp

/** How far the sheet is out, and the animation moving it. */
private class SheetMotion(start: Float) {
    var fraction by mutableFloatStateOf(start)
    var height = 0
    private var job: Job? = null

    fun animateTo(scope: CoroutineScope, target: Float) {
        job?.cancel()
        job = scope.launch {
            val spec = if (target > fraction) {
                tween<Float>(Motion.SHEET_IN, easing = Motion.Decelerate)
            } else {
                tween<Float>(Motion.SHEET_OUT, easing = Motion.Accelerate)
            }
            animate(fraction, target, animationSpec = spec) { value, _ -> fraction = value }
        }
    }

    /** A finger moved by [delta] pixels (positive down). Returns how much of it the sheet took. */
    fun dragBy(delta: Float): Float {
        if (height <= 0 || delta == 0f) return 0f
        job?.cancel()
        val before = fraction
        fraction = (fraction - delta / height).coerceIn(0f, 1f)
        return (before - fraction) * height
    }
}

/**
 * A bottom sheet over a scrim, shown while [value] is not null: it slides up as the scrim fades,
 * follows a finger dragging it (by its handle, or by content that is scrolled to its top), settles
 * or leaves on release, and slides away when [value] becomes null (back, an action, the scrim).
 *
 * The sheet draws its own surface and handle; this only moves it.
 *
 * @param onDismiss the user dragged or tapped it away; it leaves once [value] turns null
 * @param dragAnywhere false: only what takes [content]'s `handle` modifier drags it, for content
 *   that needs the vertical drags itself (a WebView)
 * @param appear animate in even when [value] is already there at the first composition
 */
@Composable
fun <T : Any> SheetHost(
    value: T?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetModifier: Modifier = Modifier,
    dragAnywhere: Boolean = true,
    appear: Boolean = false,
    content: @Composable ColumnScope.(value: T, handle: Modifier) -> Unit,
) {
    val kept = remember { Kept(value) }
    if (value != null) kept.value = value
    val present = value != null
    val motion = remember { SheetMotion(if (present && !appear) 1f else 0f) }
    var gone by remember { mutableStateOf(!present) }
    val scope = rememberCoroutineScope()
    val stillPresent = rememberUpdatedState(present)
    val dismiss = rememberUpdatedState(onDismiss)

    LaunchedEffect(present) {
        if (present) {
            gone = false
            motion.animateTo(this, 1f)
        } else if (!gone) {
            val spec = tween<Float>(Motion.SHEET_OUT, easing = Motion.Accelerate)
            animate(motion.fraction, 0f, animationSpec = spec) { fraction, _ -> motion.fraction = fraction }
            gone = true
        }
    }
    if (!present && gone) kept.value = null
    val shown = kept.value ?: return

    val flingPx = with(LocalDensity.current) { FlingVelocity.toPx() }

    fun settle(velocityDown: Float) {
        if (!sheetDismisses(motion.fraction, velocityDown, flingPx)) {
            motion.animateTo(scope, 1f)
            return
        }
        dismiss.value()
        // a dismiss that changed nothing must not leave the sheet half out
        scope.launch {
            withFrameNanos {}
            withFrameNanos {}
            if (stillPresent.value) motion.animateTo(scope, 1f)
        }
    }

    val dragState = rememberDraggableState { delta -> motion.dragBy(delta) }
    val handle = Modifier.draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        onDragStopped = { velocity -> settle(velocity) },
    )
    val nested = remember(flingPx) {
        object : NestedScrollConnection {
            // pushing back up goes to the sheet first, then to the content
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y < 0f && motion.fraction < 1f) {
                    Offset(0f, motion.dragBy(available.y))
                } else {
                    Offset.Zero
                }

            // what the content could not scroll pulls the sheet down
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    Offset(0f, motion.dragBy(available.y))
                } else {
                    Offset.Zero
                }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (motion.fraction >= 1f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }

    Box(modifier.fillMaxSize().blockInput(!present)) {
        Scrim(
            { dismiss.value() },
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = motion.fraction },
        )
        Column(
            sheetModifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { motion.height = it.height }
                .graphicsLayer { translationY = (1f - motion.fraction) * size.height }
                .then(if (dragAnywhere) Modifier.nestedScroll(nested).then(handle) else Modifier),
        ) {
            content(shown, handle)
        }
    }
}
