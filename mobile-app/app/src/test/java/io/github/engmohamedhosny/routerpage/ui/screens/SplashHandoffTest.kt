package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SPLASH_HERO_TAG
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashConcept
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashFrame
import io.github.engmohamedhosny.routerpage.ui.screens.start.START_HERO_TAG
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartScreen
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartUiState
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** D, F and DF must end with their router exactly where the start page draws its hero: no jump. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w420dp-h900dp-xhdpi")
class SplashHandoffTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun assertSameRect(width: Int, height: Int) {
        var concept by mutableStateOf<SplashConcept?>(null)
        composeRule.setContent {
            RouterPageTheme(isLowRamOverride = false) {
                Box(Modifier.requiredSize(width.dp, height.dp)) {
                    val shown = concept
                    if (shown == null) {
                        StartScreen(StartUiState(tabCount = 1), StartCallbacks())
                    } else {
                        SplashFrame(shown, { 1f }, start = StartUiState(tabCount = 1))
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val hero = composeRule.onNodeWithTag(START_HERO_TAG).fetchSemanticsNode().boundsInRoot

        for (end in listOf(SplashConcept.D, SplashConcept.F, SplashConcept.DF)) {
            concept = end
            composeRule.waitForIdle()
            val landed = composeRule.onNodeWithTag(SPLASH_HERO_TAG).fetchSemanticsNode().boundsInRoot
            assertRect("$end at ${width}x$height", hero, landed)
        }
    }

    private fun assertRect(what: String, expected: Rect, actual: Rect) {
        // a pixel of rounding
        assertEquals("$what left", expected.left, actual.left, 1f)
        assertEquals("$what top", expected.top, actual.top, 1f)
        assertEquals("$what width", expected.width, actual.width, 1f)
        assertEquals("$what height", expected.height, actual.height, 1f)
    }

    @Test
    fun regularPhone() = assertSameRect(360, 800)

    @Test
    fun smallPhone() = assertSameRect(320, 640)

    @Test
    fun largePhone() = assertSameRect(412, 892)
}
