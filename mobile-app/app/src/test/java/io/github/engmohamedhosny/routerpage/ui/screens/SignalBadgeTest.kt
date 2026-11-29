package io.github.engmohamedhosny.routerpage.ui.screens

import io.github.engmohamedhosny.routerpage.ui.screens.settings.SIGNAL_CYCLE_MS
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SIGNAL_DIM
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SIGNAL_LIT_MS
import io.github.engmohamedhosny.routerpage.ui.screens.settings.burstAlpha
import io.github.engmohamedhosny.routerpage.ui.screens.settings.innerArcAlpha
import io.github.engmohamedhosny.routerpage.ui.screens.settings.outerArcAlpha
import io.github.engmohamedhosny.routerpage.ui.screens.settings.statusDotAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timing of the About badge's signals. */
class SignalBadgeTest {

    private val exact = 0.001f

    @Test
    fun the_inner_arc_lights_first_the_outer_350_ms_later() {
        assertEquals(SIGNAL_DIM, innerArcAlpha(0f), exact)
        assertEquals(SIGNAL_DIM, outerArcAlpha(350f), exact)
        assertTrue(innerArcAlpha(350f) > 0.9f)
        for (ms in 50..750 step 50) assertTrue("$ms", innerArcAlpha(ms.toFloat()) > outerArcAlpha(ms.toFloat()))
    }

    @Test
    fun both_hold_then_fade_back_and_the_loop_repeats() {
        assertEquals(1f, innerArcAlpha(SIGNAL_LIT_MS), exact)
        assertEquals(1f, outerArcAlpha(SIGNAL_LIT_MS), exact)
        assertEquals(1f, statusDotAlpha(SIGNAL_LIT_MS), exact)
        assertEquals(SIGNAL_DIM, innerArcAlpha(2300f), exact)
        assertEquals(SIGNAL_DIM, outerArcAlpha(2300f), exact)
        assertEquals(outerArcAlpha(500f), outerArcAlpha(500f + SIGNAL_CYCLE_MS), exact)
        assertTrue(statusDotAlpha(2000f) < 0.5f)
    }

    @Test
    fun the_burst_pulses_twice_and_ends_lit() {
        assertEquals(SIGNAL_DIM, burstAlpha(0f), exact)
        assertEquals(1f, burstAlpha(1f / 3), exact)
        assertEquals(SIGNAL_DIM, burstAlpha(2f / 3), exact)
        assertEquals(1f, burstAlpha(1f), exact)
    }
}
