package io.github.engmohamedhosny.routerpage.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp

/**
 * Radii matching docs/design-handoff/HANDOFF.md §2 and the final desktop boards.
 */
@Immutable
data class RpShapes(
    val mainCard: RoundedCornerShape = RoundedCornerShape(28.dp),
    val tile: RoundedCornerShape = RoundedCornerShape(22.dp),
    val dialog: RoundedCornerShape = RoundedCornerShape(26.dp),
    val bottomSheet: RoundedCornerShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    val input: RoundedCornerShape = RoundedCornerShape(16.dp),
    val button: RoundedCornerShape = RoundedCornerShape(13.dp),
    val addressPill: RoundedCornerShape = RoundedCornerShape(20.dp),
    val badge: RoundedCornerShape = RoundedCornerShape(12.dp),
    val chip: RoundedCornerShape = RoundedCornerShape(10.dp),
    val toast: RoundedCornerShape = RoundedCornerShape(14.dp),
    val menu: RoundedCornerShape = RoundedCornerShape(16.dp),
    val menuItem: RoundedCornerShape = RoundedCornerShape(10.dp),
    val tabCount: RoundedCornerShape = RoundedCornerShape(6.dp),
)

val DefaultRpShapes: RpShapes = RpShapes()

val RouterPageMaterialShapes: Shapes = Shapes(
    extraSmall = DefaultRpShapes.chip,
    small = DefaultRpShapes.button,
    medium = DefaultRpShapes.menu,
    large = DefaultRpShapes.tile,
    extraLarge = DefaultRpShapes.mainCard,
)
