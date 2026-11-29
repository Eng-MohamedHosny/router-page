package io.github.engmohamedhosny.routerpage.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The light patterns at chosen moments, as the desktop's CSS keyframes have them. */
class RouterArtTimingTest {

    private fun assertState(glow: Float, cover: Float, state: LedState) {
        assertEquals("glow", glow, state.glow, 0.005f)
        assertEquals("cover", cover, state.cover, 0.005f)
    }

    private fun boot(percent: Float, index: Int = 0) =
        ledState(LedPattern.Boot, index, percent / 100f * 7f + index * 0.38f)

    @Test
    fun bootStartsDarkFlashesAndStaysLit() {
        assertState(0f, 1f, boot(3f))
        assertEquals(1f, boot(10f).glow, 0.005f)
        assertState(0.55f, 0f, boot(14f))
        assertState(0.55f, 0f, boot(50f))
        assertState(0f, 1f, boot(95f))
        // and again a cycle later
        assertState(0.55f, 0f, boot(150f))
    }

    @Test
    fun bootLightsComeOnOneAfterAnother() {
        // 1 s in: the first is lit, the fourth (0.38 s apart) is still dark
        assertState(0.55f, 0f, ledState(LedPattern.Boot, 0, 1f))
        assertState(0f, 1f, ledState(LedPattern.Boot, 3, 1.2f))
        assertEquals(boot(40f, 0), boot(40f, 5))
    }

    @Test
    fun chaseRunsAlongTheRow() {
        assertState(0f, 0.55f, ledState(LedPattern.Chase, 0, 0f))
        assertState(1f, 0.55f, ledState(LedPattern.Chase, 0, 0.08f * 1.9f))
        assertState(0f, 0.55f, ledState(LedPattern.Chase, 0, 0.5f * 1.9f))
        assertState(1f, 0.55f, ledState(LedPattern.Chase, 2, 0.08f * 1.9f + 0.32f))
    }

    @Test
    fun trafficJumpsBetweenLevelsEachAtItsOwnPace() {
        fun at(index: Int, percent: Float) = ledState(LedPattern.Traffic, index, percent / 100f * (0.8f + index * 0.23f))
        for (index in 0..7) {
            assertState(0.9f, 0f, at(index, 10f))
            assertState(0.25f, 0.6f, at(index, 40f))
            assertState(0.8f, 0f, at(index, 60f))
            assertState(0.15f, 0.8f, at(index, 75f))
            assertState(0.7f, 0f, at(index, 90f))
        }
    }

    @Test
    fun stepsLightAShareOfTheRow() {
        fun lit(step: Int, count: Int) = (0 until count).count { stepLedState(it, count, step).glow > 0f }
        assertEquals(0, lit(0, 6))
        assertEquals(3, lit(4, 6))
        assertEquals(6, lit(8, 6))
        assertEquals(6, lit(20, 6))
        assertState(0.85f, 0f, stepLedState(0, 5, 8))
        assertState(0f, 1f, stepLedState(4, 5, 4))
    }

    @Test
    fun theStillStateIsLit() {
        assertState(0.55f, 0f, restingLedState(LedPattern.Boot))
        assertState(0.55f, 0f, restingLedState(LedPattern.Traffic))
        assertState(0.55f, 0.55f, restingLedState(LedPattern.Chase))
    }

    @Test
    fun barAndWifi() {
        assertEquals(0.35f, barOpacity(0f), 0.005f)
        assertEquals(1f, barOpacity(1.6f), 0.005f)
        assertEquals(0.25f, wifiGlowOpacity(2.6f), 0.01f)
        assertEquals(0.9f, wifiGlowOpacity(1.3f), 0.005f)
        assertEquals(Ring(0.3f, 0.9f), wifiRing(0, 0f))
        assertNull(wifiRing(1, 1f))
        assertEquals(0.3f, wifiRing(1, 1.3f)!!.scale, 0.005f)
        assertTrue(wifiRing(0, 2.5f)!!.opacity < 0.1f)
    }

    @Test
    fun drawnRoutersAreStillAndLitWithoutAClock() {
        assertEquals(1f, frontIconLit(3, null))
        assertNull(frontWave(0, null))
        assertEquals(0f, frontAntennaDegrees(true, null))
        assertEquals(1f, appWifiOpacity(2, null))
        assertEquals(1f, appLedOpacity(5, null))
        assertEquals(0.35f, appHaloOpacity(null))
        assertEquals(0f, appAntennaDegrees(null))
        assertEquals(0f, bobOffset(null))
        assertEquals(Ring(1f, 1f), floorShadow(null))
    }

    @Test
    fun drawnRoutersMove() {
        assertEquals(0f, frontIconLit(0, 0f), 0.005f)
        assertEquals(1f, frontIconLit(0, 2f), 0.005f)
        assertEquals(1f, frontIconLit(7, 2f + 7 * 0.35f), 0.005f)
        assertEquals(-3f, frontAntennaDegrees(true, 0f), 0.005f)
        assertEquals(3f, frontAntennaDegrees(false, 0f), 0.005f)
        assertEquals(1f, appLedOpacity(0, 0.4f))
        assertEquals(0.25f, appLedOpacity(0, 1.2f))
        assertEquals(0.18f, appWifiOpacity(-1, 0f), 0.005f)
        assertEquals(-8f, bobOffset(1.6f), 0.005f)
    }
}
