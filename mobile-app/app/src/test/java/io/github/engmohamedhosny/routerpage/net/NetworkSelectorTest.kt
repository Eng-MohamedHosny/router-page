package io.github.engmohamedhosny.routerpage.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkSelectorTest {

    private val wifi = FakeNetwork("wlan0", "192.168.1.23/24", defaultV4 = true)
    private val ethernet = FakeNetwork("eth0", "192.168.5.10/24")

    private fun select(target: String, vararg networks: LanNetwork) = selectNetwork(ip(target), networks.toList())

    @Test
    fun `the network whose prefix contains the target wins, default route or not`() {
        assertSame(ethernet, select("192.168.5.1", wifi, ethernet))
        assertSame(wifi, select("192.168.1.1", ethernet, wifi))
    }

    @Test
    fun `the most specific prefix wins`() {
        val wide = FakeNetwork("wide", "10.0.0.5/8", defaultV4 = true)
        val narrow = FakeNetwork("narrow", "10.1.2.5/24")

        assertSame(narrow, select("10.1.2.1", wide, narrow))
        assertSame(wide, select("10.9.9.9", wide, narrow))
    }

    @Test
    fun `otherwise the network with a default route, as for a bridged modem`() {
        assertSame(wifi, select("192.168.100.1", ethernet, wifi))
    }

    @Test
    fun `otherwise nothing`() {
        assertNull(select("192.168.100.1", ethernet))
        assertNull(select("192.168.1.1"))
    }

    @Test
    fun `the default route has to be of the target's family`() {
        val v6Only = FakeNetwork("v6", "fd00::5/64", defaultV6 = true)

        assertNull(select("192.168.100.1", v6Only))
        assertSame(v6Only, select("fd11::1", wifi, v6Only))
        assertSame(v6Only, select("fd00::1", wifi, v6Only))
    }

    @Test
    fun `prefix containment is bit exact`() {
        val prefix = IpPrefix(ip("172.16.20.1"), 22)

        assertTrue(prefix.contains(ip("172.16.23.254")))
        assertFalse(prefix.contains(ip("172.16.24.1")))
        assertFalse(prefix.contains(ip("fd00::1")))
        assertFalse(IpPrefix(ip("10.0.0.1"), 0).contains(ip("192.168.1.1")))
        assertTrue(IpPrefix(ip("10.0.0.1"), 32).contains(ip("10.0.0.1")))
    }
}
