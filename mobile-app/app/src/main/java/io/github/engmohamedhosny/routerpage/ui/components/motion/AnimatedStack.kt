package io.github.engmohamedhosny.routerpage.ui.components.motion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * The items to draw: those of [now] in their order, with the ones that left since [drawn] kept
 * where they were until their exit has run.
 */
fun <K> mergePresence(drawn: List<K>, now: List<K>): List<K> {
    val result = ArrayList(now)
    drawn.forEachIndexed { index, item ->
        if (item !in now) {
            // after the nearest earlier item that is still drawn
            val before = drawn.subList(0, index).lastOrNull { it in result }
            result.add(if (before == null) 0 else result.indexOf(before) + 1, item)
        }
    }
    return result
}

private class Drawn<K>(var items: List<K>)

/**
 * A column of short-lived rows (toasts): each slides and fades in when it appears and out when it
 * is removed from [items].
 */
@Composable
fun <K : Any> AnimatedStack(
    items: List<K>,
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable (K) -> Unit,
) {
    val drawn = remember { Drawn(items) }
    // bumped when a row has finished leaving, to draw the column without it
    var removals by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION")
    removals
    drawn.items = mergePresence(drawn.items, items)
    Column(modifier, verticalArrangement = arrangement) {
        drawn.items.forEach { item ->
            key(item) {
                val state = remember { MutableTransitionState(false) }
                state.targetState = item in items
                AnimatedVisibility(
                    visibleState = state,
                    enter = slideInVertically(tween(Motion.SHEET_OUT, easing = Motion.Decelerate)) { it } +
                        fadeIn(tween(Motion.SHEET_OUT)) +
                        expandVertically(tween(Motion.SHEET_OUT), clip = false),
                    exit = slideOutVertically(tween(Motion.DIALOG_OUT, easing = Motion.Accelerate)) { it / 2 } +
                        fadeOut(tween(Motion.DIALOG_OUT)) +
                        shrinkVertically(tween(Motion.SHEET_OUT), clip = false),
                ) {
                    content(item)
                }
                LaunchedEffect(state.isIdle, state.currentState) {
                    if (state.isIdle && !state.currentState && !state.targetState) {
                        drawn.items = drawn.items - item
                        removals++
                    }
                }
            }
        }
    }
}
