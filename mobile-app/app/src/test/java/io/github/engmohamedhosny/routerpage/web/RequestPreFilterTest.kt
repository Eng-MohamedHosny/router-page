package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.web.IpLiteralClassifier.IpClass
import io.github.engmohamedhosny.routerpage.web.RequestPreFilter.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestPreFilterTest {

    @Test
    fun `non-http and non-https schemes are rejected`() {
        val blocked = listOf("file", "content", "intent", "javascript", "android-app", "data", "blob", "ftp", "ws", "wss", "", null)
        for (scheme in blocked) {
            assertTrue("expected $scheme to be blocked", RequestPreFilter.evaluate(scheme, "192.168.1.1") is Decision.Block)
        }
    }

    @Test
    fun `public IPv4 literals are rejected immediately`() {
        val publicV4 = listOf(
            "8.8.8.8",
            "1.1.1.1",
            "93.184.216.34",
            "172.15.255.255",
            "172.32.0.1",
            "100.63.255.255",
            "100.128.0.1",
            "192.167.1.1",
            "192.169.1.1",
            "8.8.8.8.",
        )
        for (ip in publicV4) {
            assertEquals("ip=$ip", IpClass.PUBLIC, IpLiteralClassifier.parseIpLiteral(ip))
            assertTrue("expected $ip blocked", RequestPreFilter.evaluate("http", ip) is Decision.Block)
            assertTrue("expected https://$ip blocked", RequestPreFilter.evaluate("HTTPS", ip) is Decision.Block)
        }
    }

    @Test
    fun `public IPv6 and IPv4-mapped public literals are rejected immediately`() {
        val publicV6 = listOf(
            "2001:4860:4860::8888",
            "[2606:4700:4700::1111]",
            "2001:db8::1",
            "64:ff9b::8.8.8.8",
            "::ffff:8.8.8.8",
            "[::ffff:8.8.8.8]",
            "::ffff:0808:0808",
            "0:0:0:0:0:ffff:1.1.1.1",
            "::FFFF:172.32.0.1",
        )
        for (ip in publicV6) {
            assertEquals("ip=$ip", IpClass.PUBLIC, IpLiteralClassifier.parseIpLiteral(ip))
            assertTrue("expected $ip blocked", RequestPreFilter.evaluate("https", ip) is Decision.Block)
        }
    }

    @Test
    fun `private IPv4, IPv6, and IPv4-mapped private literals pass through to the proxy`() {
        val privateIps = listOf(
            "10.0.0.1",
            "10.0.2.2",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.1",
            "192.168.1.250",
            "100.64.0.1",
            "100.127.255.254",
            "fc00::1",
            "[fd12:3456:789a::1]",
            "::ffff:192.168.1.1",
            "[::ffff:10.0.2.2]",
            "::ffff:c0a8:0101",
            "::ffff:100.64.0.1",
        )
        for (ip in privateIps) {
            assertEquals("ip=$ip", IpClass.PRIVATE, IpLiteralClassifier.parseIpLiteral(ip))
            assertEquals("expected $ip to pass", Decision.Pass, RequestPreFilter.evaluate("http", ip))
            assertEquals("expected https://$ip to pass", Decision.Pass, RequestPreFilter.evaluate("https", ip))
        }
    }

    @Test
    fun `loopback, link-local, and reserved literals pass through so the proxy enforces scope`() {
        assertEquals(IpClass.LOOPBACK, IpLiteralClassifier.parseIpLiteral("127.0.0.1"))
        assertEquals(IpClass.LOOPBACK, IpLiteralClassifier.parseIpLiteral("::1"))
        assertEquals(IpClass.LOOPBACK, IpLiteralClassifier.parseIpLiteral("[::ffff:127.0.0.1]"))
        assertEquals(IpClass.LINK_LOCAL, IpLiteralClassifier.parseIpLiteral("169.254.1.1"))
        assertEquals(IpClass.LINK_LOCAL, IpLiteralClassifier.parseIpLiteral("fe80::1"))
        assertEquals(IpClass.LINK_LOCAL, IpLiteralClassifier.parseIpLiteral("[fe80::1%wlan0]"))
        assertEquals(IpClass.RESERVED, IpLiteralClassifier.parseIpLiteral("0.0.0.0"))
        assertEquals(IpClass.RESERVED, IpLiteralClassifier.parseIpLiteral("::"))
        assertEquals(IpClass.RESERVED, IpLiteralClassifier.parseIpLiteral("224.0.0.1"))
        assertEquals(IpClass.RESERVED, IpLiteralClassifier.parseIpLiteral("ff02::1"))

        val nonPublic = listOf("127.0.0.1", "[::1]", "169.254.1.1", "[fe80::1]", "0.0.0.0")
        for (ip in nonPublic) {
            assertEquals("expected $ip to pass to proxy", Decision.Pass, RequestPreFilter.evaluate("http", ip))
        }
    }

    @Test
    fun `hostnames pass through without DNS lookup`() {
        val hosts = listOf(
            "example.com",
            "content-autofill.googleapis.com",
            "router.local",
            "tplinkwifi.net",
            "myrouter",
            "nonexistent.invalid",
            "256.1.1.1",
        )
        for (host in hosts) {
            assertNull("expected $host not to parse as IP", IpLiteralClassifier.parseIpLiteral(host))
            assertEquals("expected $host to pass", Decision.Pass, RequestPreFilter.evaluate("https", host))
        }
    }

    @Test
    fun `empty host is rejected`() {
        assertTrue(RequestPreFilter.evaluate("http", null) is Decision.Block)
        assertTrue(RequestPreFilter.evaluate("http", "") is Decision.Block)
        assertTrue(RequestPreFilter.evaluate("https", "   ") is Decision.Block)
    }
}
