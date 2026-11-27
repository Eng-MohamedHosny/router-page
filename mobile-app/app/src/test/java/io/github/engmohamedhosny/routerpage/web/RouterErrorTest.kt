package io.github.engmohamedhosny.routerpage.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterErrorTest {

    @Test
    fun `all documented proxy error codes map to a code and explanation`() {
        val codes = listOf(
            "out-of-scope",
            "dns",
            "unreachable",
            "timeout",
            "tls-handshake",
            "pin-mismatch",
            "vpn-lockdown",
            "no-lan-network",
        )
        for (code in codes) {
            val error = RouterError.fromProxyHeaders(mapOf("X-RouterPage-Error" to code))
            assertNotNull("missing mapping for $code", error)
            assertEquals(code, error!!.code)
            assertTrue("blank explanation for $code", error.explanation.isNotBlank())
        }
    }

    @Test
    fun `header lookup is case-insensitive and trims whitespace`() {
        val error = RouterError.fromProxyHeaders(mapOf("x-routerpage-error" to "  TLS-HANDSHAKE  "))
        assertNotNull(error)
        assertEquals("tls-handshake", error!!.code)
    }

    @Test
    fun `absent or blank header returns null so normal router HTTP errors are preserved`() {
        assertNull(RouterError.fromProxyHeaders(null))
        assertNull(RouterError.fromProxyHeaders(emptyMap()))
        assertNull(RouterError.fromProxyHeaders(mapOf("Content-Type" to "text/html")))
        assertNull(RouterError.fromProxyHeaders(mapOf("X-RouterPage-Error" to "   ")))
    }

    @Test
    fun `unknown proxy error code still produces a readable error`() {
        val error = RouterError.fromProxyHeaders(mapOf("X-RouterPage-Error" to "future-code"))
        assertNotNull(error)
        assertEquals("future-code", error!!.code)
        assertTrue(error.explanation.contains("future-code"))
    }

    @Test
    fun `WebView main-frame error codes map cleanly`() {
        assertEquals("dns", RouterError.fromWebViewError(-2).code)
        assertEquals("proxy-auth", RouterError.fromWebViewError(-5).code)
        assertEquals("unreachable", RouterError.fromWebViewError(-6).code)
        assertEquals("timeout", RouterError.fromWebViewError(-8).code)
        assertEquals("tls-handshake", RouterError.fromWebViewError(-11).code)
        assertEquals("webview-error--99", RouterError.fromWebViewError(-99).code)
    }
}
