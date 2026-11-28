package io.github.engmohamedhosny.routerpage.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.components.motion.SheetHost
import io.github.engmohamedhosny.routerpage.ui.components.motion.mergePresence
import io.github.engmohamedhosny.routerpage.ui.components.motion.sheetDismisses
import io.github.engmohamedhosny.routerpage.ui.components.motion.swipeDismisses
import io.github.engmohamedhosny.routerpage.ui.components.motion.swipeToClose
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The release rules of the draggable sheet and the swiped tab card, and the two gestures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class MotionTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a sheet leaves on a downward fling or once mostly dragged out`() {
        assertTrue(sheetDismisses(openFraction = 0.95f, velocityDown = 2_000f, flingThreshold = 1_000f))
        assertFalse(sheetDismisses(openFraction = 0.2f, velocityDown = -2_000f, flingThreshold = 1_000f))
        assertTrue(sheetDismisses(openFraction = 0.4f, velocityDown = 0f, flingThreshold = 1_000f))
        assertFalse(sheetDismisses(openFraction = 0.8f, velocityDown = 100f, flingThreshold = 1_000f))
    }

    @Test
    fun `a card goes when dragged far, or flung on its way`() {
        assertTrue(swipeDismisses(offset = 200f, velocity = 0f, width = 300f, flingThreshold = 1_000f))
        assertTrue(swipeDismisses(offset = -200f, velocity = 0f, width = 300f, flingThreshold = 1_000f))
        assertFalse(swipeDismisses(offset = 60f, velocity = 0f, width = 300f, flingThreshold = 1_000f))
        assertTrue(swipeDismisses(offset = -60f, velocity = -2_000f, width = 300f, flingThreshold = 1_000f))
        // flung back: it stays
        assertFalse(swipeDismisses(offset = 200f, velocity = -2_000f, width = 300f, flingThreshold = 1_000f))
        assertFalse(swipeDismisses(offset = 0f, velocity = 2_000f, width = 300f, flingThreshold = 1_000f))
    }

    @Test
    fun `a row that left is drawn where it was until it has gone`() {
        assertEquals(listOf("a", "b", "c"), mergePresence(listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals(listOf("a", "b", "c"), mergePresence(listOf("a", "b"), listOf("b", "c")))
        assertEquals(listOf("a"), mergePresence(listOf("a"), emptyList()))
        assertEquals(listOf("a", "b"), mergePresence(emptyList(), listOf("a", "b")))
    }

    @Test
    fun `a swiped card closes either way, a short drag comes back`() {
        val closed = mutableStateListOf<String>()
        compose.setContent {
            Box(Modifier.requiredSize(360.dp, 400.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .testTag("card")
                        .swipeToClose("card") { closed.add("card") },
                )
            }
        }
        compose.onNodeWithTag("card").performTouchInput {
            swipeRight(startX = centerX, endX = centerX + 30f, durationMillis = 1_000)
        }
        compose.waitForIdle()
        assertTrue(closed.isEmpty())

        compose.onNodeWithTag("card").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf("card"), closed.toList())
    }

    @Test
    fun `a sheet is dragged away and one dragged up stays`() {
        var open by mutableStateOf<String?>(null)
        var dismissed = 0
        compose.setContent {
            RouterPageTheme(isLowRamOverride = false) {
                Box(Modifier.fillMaxSize()) {
                    SheetHost(open, onDismiss = { dismissed++; open = null }) { title, _ ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .background(Color.White)
                                .testTag("sheet"),
                        ) {
                            Text(title)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Sheet").assertDoesNotExist()
        compose.runOnIdle { open = "Sheet" }
        compose.onNodeWithText("Sheet").assertIsDisplayed()

        compose.onNodeWithTag("sheet").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        compose.onNodeWithText("Sheet").assertIsDisplayed()

        compose.onNodeWithTag("sheet").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
        compose.onNodeWithText("Sheet").assertDoesNotExist()
    }
}
