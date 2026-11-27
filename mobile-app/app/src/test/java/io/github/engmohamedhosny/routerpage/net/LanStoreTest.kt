package io.github.engmohamedhosny.routerpage.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread
import kotlin.system.measureTimeMillis

class LanStoreTest {

    private val store = LanStore()
    private val wifi = FakeNetwork("wlan0")

    @Test
    fun `networks are replaced and removed by key`() {
        val updated = FakeNetwork("wlan0", "192.168.1.5/24")
        store.put("a", wifi)
        store.put("a", updated)

        assertEquals(listOf(updated), store.current())
        store.remove("a")
        assertTrue(store.current().isEmpty())
    }

    @Test
    fun `a VPN is active while any of them is up`() {
        assertFalse(store.vpnActive)
        store.vpnUp("v1")
        store.vpnUp("v2")
        store.vpnDown("v1")
        assertTrue(store.vpnActive)
        store.vpnDown("v2")
        assertFalse(store.vpnActive)
    }

    @Test
    fun `cellular is active while any cellular network is up`() {
        assertFalse(store.cellularActive)
        store.cellularUp("c1")
        store.cellularUp("c2")
        store.cellularDown("c1")
        assertTrue(store.cellularActive)
        store.cellularDown("c2")
        assertFalse(store.cellularActive)
    }

    @Test
    fun `right after registration it waits for the first report`() {
        store.expectReports(5_000)
        thread {
            Thread.sleep(100)
            store.put("a", wifi)
        }

        assertEquals(listOf(wifi), store.current())
    }

    @Test
    fun `with no report it waits once, within the window only`() {
        store.expectReports(200)

        assertTrue(store.current().isEmpty())
        val again = measureTimeMillis { assertTrue(store.current().isEmpty()) }

        assertTrue("$again ms", again < 150)
    }
}
