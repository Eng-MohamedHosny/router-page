package io.github.engmohamedhosny.routerpage.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ScopeTest {

    private fun classify(literal: String) = Scope.classify(InetAddress.getByName(literal))

    private fun allowed(host: String, scope: Scope = Scope()) = scope.check(host) is ScopeDecision.Allowed

    @Test
    fun `private ranges are in scope`() {
        listOf(
            "10.0.0.1", "10.0.2.2", "172.16.0.1", "172.31.255.254", "192.168.1.1", "192.168.100.1",
            "100.64.0.1", "100.127.255.255", "fc00::1", "fd12:3456::1", "::ffff:192.168.1.1", "[fd00::1]",
        ).forEach { assertTrue(it, allowed(it)) }
    }

    @Test
    fun `public, link-local, reserved and loopback targets are refused`() {
        listOf(
            "8.8.8.8", "172.15.255.255", "172.32.0.1", "192.169.0.1", "100.63.255.255", "100.128.0.1",
            "169.254.1.1", "fe80::1", "febf::1", "224.0.0.1", "255.255.255.255", "0.0.0.0", "::",
            "2001:4860:4860::8888", "::ffff:8.8.8.8", "127.0.0.1", "::1", "localhost", "",
        ).forEach { assertTrue(it, !allowed(it)) }
    }

    @Test
    fun `classes are what the diagnostics will name`() {
        assertEquals(AddressClass.LINK_LOCAL, classify("169.254.10.10"))
        assertEquals(AddressClass.LINK_LOCAL, classify("fe80::abcd"))
        assertEquals(AddressClass.LOOPBACK, classify("127.5.5.5"))
        assertEquals(AddressClass.PUBLIC, classify("1.1.1.1"))
    }

    @Test
    fun `loopback only behind the explicit test flag`() {
        assertTrue(allowed("127.0.0.1", Scope(allowLoopback = true)))
    }

    @Test
    fun `a name is resolved once and the validated address is what gets dialled`() {
        var lookups = 0
        val scope = Scope({ lookups++; listOf(InetAddress.getByName("192.168.1.1")) })

        val decision = scope.check("mediarouter.home") as ScopeDecision.Allowed

        assertEquals("192.168.1.1", decision.address.hostAddress)
        assertEquals(1, lookups)
    }

    @Test
    fun `a mixed public and private answer is refused`() {
        val scope = Scope({ listOf(InetAddress.getByName("192.168.1.1"), InetAddress.getByName("8.8.8.8")) })
        assertTrue(scope.check("rebind.example") is ScopeDecision.Refused)
    }

    @Test
    fun `authority parsing`() {
        assertEquals(Authority("192.168.1.1", 443), Authority.parse("192.168.1.1", 443))
        assertEquals(Authority("fd00::1", 8443), Authority.parse("[fd00::1]:8443", 443))
        assertNull(Authority.parse("fd00::1:443", 443))
        assertNull(Authority.parse("host:99999", 443))
        assertNull(Authority.parse("user@host:80", 80))
        assertNull(Authority.parse(":80", 80))
    }

    @Test
    fun `IP literals are never SNI candidates`() {
        assertTrue(isIpLiteral("192.168.1.1"))
        assertTrue(isIpLiteral("[fd00::1]"))
        assertTrue(!isIpLiteral("mediarouter.home"))
    }
}
