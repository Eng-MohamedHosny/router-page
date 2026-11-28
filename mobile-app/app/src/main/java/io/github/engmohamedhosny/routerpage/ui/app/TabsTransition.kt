package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.blockInput

/**
 * The way in and out of the tab switcher: the page being left shrinks into the card of the current
 * tab while the switcher fades in behind it, and grows back out of it on the way back.
 *
 * @param selectedCard where the current tab's card is, from the root; read while drawing
 */
@Composable
fun TabsTransition(
    current: AppScreen,
    selectedCard: () -> Rect?,
    switcher: @Composable () -> Unit,
    page: @Composable (AppScreen) -> Unit,
) {
    val switching = current == AppScreen.Tabs
    // the screen the switcher was opened from, or is being left for
    val under = remember { arrayOf(if (switching) AppScreen.Browser else current) }
    if (!switching) under[0] = current

    val progress = remember { Animatable(if (switching) 1f else 0f) }
    LaunchedEffect(switching) {
        progress.animateTo(if (switching) 1f else 0f, tween(Motion.TABS, easing = Motion.Emphasized))
    }
    val showSwitcher by remember(switching) { derivedStateOf { switching || progress.value > 0f } }
    val showPage by remember(switching) { derivedStateOf { !switching || progress.value < 1f } }

    Box(Modifier.fillMaxSize()) {
        if (showSwitcher) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (progress.value * 1.6f).coerceAtMost(1f) }
                    .blockInput(!switching),
            ) {
                switcher()
            }
        }
        if (showPage) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { shrinkInto(progress.value, selectedCard()) }
                    .blockInput(switching),
            ) {
                page(under[0])
            }
        }
    }
}

private val CardRadius = 20.dp

/** The full page at [progress] 0, inside [card] (its top part) at 1. */
private fun GraphicsLayerScope.shrinkInto(progress: Float, card: Rect?) {
    if (progress <= 0f || size.width <= 0f) return
    // no card to aim at yet (a tab just made): the middle of the screen
    val target = card
        ?: Rect(size.width * 0.25f, size.height * 0.25f, size.width * 0.75f, size.height * 0.75f)
    val end = target.width / size.width
    val scale = 1f + (end - 1f) * progress
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = scale
    scaleY = scale
    translationX = target.left * progress
    translationY = target.top * progress
    val endHeight = (target.height / end).coerceAtMost(size.height)
    shape = TopPart(
        height = size.height + (endHeight - size.height) * progress,
        radius = CardRadius.toPx() / scale * progress,
    )
    clip = true
    // the card itself shows through at the end
    alpha = 1f - ((progress - 0.65f) / 0.35f).coerceIn(0f, 1f)
}

private class TopPart(private val height: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, 0f, size.width, height, CornerRadius(radius)))
}
