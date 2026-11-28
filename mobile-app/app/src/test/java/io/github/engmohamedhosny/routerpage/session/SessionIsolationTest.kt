package io.github.engmohamedhosny.routerpage.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure JVM tests for the §5 / §18 router-switch wipe rules in [SessionIsolation.kt]:
 * switching routers inside a tab while other tabs stay open must wipe the previous host as well
 * as the new one (unless still open in another tab), without logging other tabs out.
 */
class SessionIsolationTest {

    private val routerA = RouterTarget("http://192.168.1.1", "rA")
    private val routerB = RouterTarget("https://192.168.1.2:8443/", "rB")
    private val routerC = RouterTarget("http://192.168.1.250", "rC")

    @Test
    fun `single tab always wipes everything on fresh open and on switch`() {
        assertEquals(OpenWipePlan.Everything, wipeForOpen(routerA, previous = null, others = emptyList()))
        assertEquals(OpenWipePlan.Everything, wipeForOpen(routerB, previous = routerA, others = emptyList()))
    }

    @Test
    fun `fresh open with other tabs open wipes only the new host unless shared`() {
        assertEquals(
            OpenWipePlan.Hosts(listOf(HostWipe("192.168.1.2", setOf(8443)))),
            wipeForOpen(routerB, previous = null, others = listOf(routerC)),
        )
        assertEquals(
            OpenWipePlan.Hosts(emptyList()),
            wipeForOpen(routerC, previous = null, others = listOf(routerC)),
        )
        // different saved router or typed address at the same IP still wipes the host
        assertEquals(
            OpenWipePlan.Hosts(listOf(HostWipe("192.168.1.250"))),
            wipeForOpen(routerC.copy(routerId = "other"), previous = null, others = listOf(routerC)),
        )
        assertEquals(
            OpenWipePlan.Hosts(listOf(HostWipe("192.168.1.250"))),
            wipeForOpen(routerC.copy(routerId = null), previous = null, others = listOf(routerC)),
        )
    }

    @Test
    fun `switching routers inside a tab while another tab is open wipes previous and next hosts`() {
        val plan = wipeForOpen(next = routerB, previous = routerA, others = listOf(routerC))

        assertEquals(
            OpenWipePlan.Hosts(
                listOf(
                    HostWipe("192.168.1.1", emptySet()),
                    HostWipe("192.168.1.2", setOf(8443)),
                ),
            ),
            plan,
        )
    }

    @Test
    fun `switching to a router shared with another tab still wipes the previous host`() {
        val plan = wipeForOpen(next = routerC, previous = routerA, others = listOf(routerC))

        assertEquals(
            OpenWipePlan.Hosts(listOf(HostWipe("192.168.1.1"))),
            plan,
        )
    }

    @Test
    fun `switching away from a router still open in another tab keeps previous host intact`() {
        val plan = wipeForOpen(next = routerB, previous = routerA, others = listOf(routerA))

        assertEquals(
            OpenWipePlan.Hosts(listOf(HostWipe("192.168.1.2", setOf(8443)))),
            plan,
        )
    }

    @Test
    fun `switching between two routers on the same host deduplicates the host and merges non-default ports`() {
        val prev = RouterTarget("http://192.168.1.1:8080/", "r1")
        val next = RouterTarget("https://192.168.1.1:8443/", "r2")

        val plan = wipeForOpen(next = next, previous = prev, others = listOf(routerC))

        assertEquals(
            OpenWipePlan.Hosts(listOf(HostWipe("192.168.1.1", setOf(8080, 8443)))),
            plan,
        )
    }

    @Test
    fun `switching when both previous and next are open in other tabs wipes nothing`() {
        val plan = wipeForOpen(next = routerC, previous = routerA, others = listOf(routerA, routerC))

        assertEquals(OpenWipePlan.Hosts(emptyList()), plan)
    }

    @Test
    fun `nonDefaultPortOf ignores default ports and keeps custom ports`() {
        assertNull(nonDefaultPortOf("http://192.168.1.1/"))
        assertNull(nonDefaultPortOf("http://192.168.1.1:80/"))
        assertNull(nonDefaultPortOf("https://192.168.1.1:443/"))
        assertEquals(8080, nonDefaultPortOf("http://192.168.1.1:8080/"))
        assertEquals(18608, nonDefaultPortOf("https://10.0.2.2:18608/admin"))
    }
}
