package io.github.engmohamedhosny.routerpage.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which phones get a still picture instead of the 3D router. */
class Router3DSupportTest {

    private val gib = 1L shl 30

    private fun still(
        lowRamDevice: Boolean = false,
        totalMemory: Long = 6 * gib,
        noWebGl: Boolean = false,
        forced: Boolean = false,
    ) = Router3DSupport.useStill(lowRamDevice, totalMemory, noWebGl, forced)

    @Test
    fun aStrongPhoneGetsThe3dRouter() {
        assertFalse(still())
        assertFalse(still(totalMemory = 3 * gib))
    }

    @Test
    fun underThreeGibIsAStill() {
        assertTrue(still(totalMemory = 3 * gib - 1))
        assertTrue(still(totalMemory = 2 * gib))
    }

    @Test
    fun theOtherReasonsAreEnoughOnTheirOwn() {
        assertTrue(still(lowRamDevice = true))
        assertTrue(still(noWebGl = true))
        assertTrue(still(forced = true))
    }

    @Test
    fun unknownMemoryDoesNotCountAgainstThePhone() {
        assertFalse(still(totalMemory = 0))
    }
}
