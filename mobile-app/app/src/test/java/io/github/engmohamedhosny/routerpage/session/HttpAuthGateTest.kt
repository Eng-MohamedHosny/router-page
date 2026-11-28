package io.github.engmohamedhosny.routerpage.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpAuthGateTest {

    private val calls = ArrayList<String>()
    private val gate = HttpAuthGate(
        object : AuthGatePort {
            override fun noteAuthChallenge(host: String) {
                calls += "note $host"
            }

            override fun armAuth(host: String) {
                calls += "arm $host"
            }

            override fun disarmAuth(host: String) {
                calls += "disarm $host"
            }

            override fun closeTunnels(host: String) {
                calls += "close $host"
            }
        },
    )

    @Test
    fun `disarming also drops the connections`() {
        gate.disarm("192.168.1.1")
        assertEquals(listOf("disarm 192.168.1.1", "close 192.168.1.1"), calls)
        calls.clear()
        gate.disarm("")
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a wipe of everything disarms every host that ever challenged or was armed`() {
        gate.challenged("192.168.1.1")
        gate.arm("192.168.1.1")
        gate.challenged("Router.LAN")
        calls.clear()

        gate.disarmAll()
        assertEquals(
            setOf("disarm 192.168.1.1", "close 192.168.1.1", "disarm router.lan", "close router.lan"),
            calls.toSet(),
        )
        // and again after the next wipe: Chromium keeps its cache for the whole process
        calls.clear()
        gate.disarmAll()
        assertEquals(4, calls.size)
    }

    @Test
    fun `only the same router at the same address shares the auth`() {
        val home = RouterTarget("http://192.168.1.1", "r1")
        assertTrue(sharesAuth(home, listOf(RouterTarget("https://192.168.1.1/x", "r1"))))
        assertFalse(sharesAuth(home, emptyList()))
        assertFalse(sharesAuth(home, listOf(home.copy(routerId = null), home.copy(routerId = "r2"))))
        assertFalse(sharesAuth(home, listOf(RouterTarget("http://192.168.1.2", "r1"))))
    }
}
