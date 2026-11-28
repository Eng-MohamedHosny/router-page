package io.github.engmohamedhosny.routerpage.net

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.readReply
import io.github.engmohamedhosny.routerpage.mock.send
import io.github.engmohamedhosny.routerpage.proxy.DialException
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.ScopeDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList

class LanDialerTest {

    private val eperm = SocketException("Binding socket to network 100 failed: EPERM (Operation not permitted)")

    private fun wifi(bindFailure: IOException? = null) =
        FakeNetwork("wlan0", "192.168.1.23/24", defaultV4 = true, bindFailure = bindFailure)

    private fun failure(dialer: LanDialer, target: String = "192.168.1.1"): ProxyError =
        assertThrows(DialException::class.java) { dialer.connect(ip(target), 80, 1000) }.error

    @Test
    fun `no network that reaches the target`() {
        assertEquals(ProxyError.NO_LAN_NETWORK, failure(LanDialer(FakeLan())))
        val offLink = FakeLan(listOf(FakeNetwork("eth0", "192.168.5.10/24")))
        assertEquals(ProxyError.NO_LAN_NETWORK, failure(LanDialer(offLink)))
    }

    @Test
    fun `a refused bind with a VPN up is a lockdown`() {
        val lan = FakeLan(listOf(wifi(bindFailure = eperm)), vpnActive = true)

        assertEquals(ProxyError.VPN_LOCKDOWN, failure(LanDialer(lan, ::LoopbackSocket)))
    }

    @Test
    fun `a refused bind without a VPN is just unreachable`() {
        val lan = FakeLan(listOf(wifi(bindFailure = eperm)))

        assertEquals(ProxyError.UNREACHABLE, failure(LanDialer(lan, ::LoopbackSocket)))
    }

    @Test
    fun `EPERM from connect with a VPN up is a lockdown too`() {
        val lan = FakeLan(listOf(wifi()), vpnActive = true)

        assertEquals(ProxyError.VPN_LOCKDOWN, failure(LanDialer(lan) { LoopbackSocket(eperm) }))
        // Anything else stays what it is, VPN or not.
        assertEquals(ProxyError.UNREACHABLE, failure(LanDialer(lan) { LoopbackSocket(SocketTimeoutException("slow")) }))
    }

    @Test
    fun `the socket is bound to the selected network before it connects, and closed on failure`() {
        val network = wifi()
        val socket = LoopbackSocket(SocketException("Connection refused"))
        val seen = CopyOnWriteArrayList<Any>()

        assertThrows(DialException::class.java) {
            LanDialer(FakeLan(listOf(network))) { socket }.connect(ip("192.168.1.1"), 8080, 1000) { seen += it }
        }

        assertEquals(listOf(socket), network.bound.toList())
        assertEquals(listOf<Any>(socket), seen.toList())
        assertEquals(8080, socket.asked!!.port)
        assertTrue(socket.isClosed)
    }

    @Test
    fun `loopback, a test-only target, is not bound`() {
        MockRouter().use { router ->
            LanDialer(FakeLan()).connect(ip("127.0.0.1"), router.ports.http, 1000).use { assertTrue(it.isConnected) }
        }
    }

    @Test
    fun `IP literals are never looked up`() {
        val network = wifi()
        val dialer = LanDialer(FakeLan(listOf(network)))

        assertEquals(listOf(ip("192.168.1.1")), dialer.resolve("192.168.1.1"))
        assertEquals(listOf(ip("fd00::1")), dialer.resolve("fd00::1"))
        // Even with no network: the dial is what then says so.
        assertEquals(listOf(ip("10.0.0.1")), LanDialer(FakeLan()).resolve("10.0.0.1"))
        assertTrue(network.lookups.isEmpty())
    }

    @Test
    fun `names are looked up on the LAN networks, default route first`() {
        val ethernet = FakeNetwork("eth0", "192.168.5.10/24", names = mapOf("nas" to "192.168.5.2"))
        val main = FakeNetwork("wlan0", "192.168.1.23/24", defaultV4 = true, names = mapOf("router.home" to "192.168.1.1"))
        val dialer = LanDialer(FakeLan(listOf(ethernet, main)))

        assertEquals(listOf(ip("192.168.1.1")), dialer.resolve("router.home"))
        assertTrue(ethernet.lookups.isEmpty())
        assertEquals(listOf(ip("192.168.5.2")), dialer.resolve("nas"))
        assertThrows(UnknownHostException::class.java) { dialer.resolve("nowhere") }
    }

    @Test
    fun `lookups report a missing network and a lockdown as such`() {
        val none = assertThrows(DialException::class.java) { LanDialer(FakeLan()).resolve("router.home") }
        assertEquals(ProxyError.NO_LAN_NETWORK, none.error)

        val locked = LanDialer(FakeLan(listOf(wifi(bindFailure = eperm)), vpnActive = true), ::LoopbackSocket)
        assertEquals(ProxyError.VPN_LOCKDOWN, assertThrows(DialException::class.java) { locked.resolve("x") }.error)

        // The scope passes the typed reason on.
        val decision = Scope(LanDialer(FakeLan())).check("router.home") as ScopeDecision.Refused
        assertEquals(ProxyError.NO_LAN_NETWORK, decision.error)
    }

    @Test
    fun `the proxy resolves and dials every path through the bound network`() {
        val router = MockRouter()
        val network = FakeNetwork(
            "wlan0", "192.168.7.2/24", defaultV4 = true, names = mapOf("router.home" to "192.168.7.1"),
        )
        val dialer = LanDialer(FakeLan(listOf(network)), ::LoopbackSocket)
        ProxyClient(Scope(dialer), dialer).use { client ->
            router.use {
                val forwarded = client.forward("GET", "http://router.home:${router.ports.http}/xhr")
                assertEquals("xhr-ok", forwarded.decodedBody)

                client.tunnel("192.168.7.1:${router.ports.http}").use { socket ->
                    socket.send("GET /xhr HTTP/1.1\r\nHost: r\r\nConnection: close\r\n\r\n")
                    assertEquals("xhr-ok", readReply(socket).body)
                }

                client.tls("192.168.7.1", router.ports.tls).use { tls ->
                    tls.send("GET /xhr HTTP/1.1\r\nHost: r\r\nConnection: close\r\n\r\n")
                    assertEquals("xhr-ok", readReply(tls).body)
                }
            }
        }
        assertEquals(3, network.bound.size)
        assertEquals(listOf("router.home"), network.lookups.toList())
    }
}
