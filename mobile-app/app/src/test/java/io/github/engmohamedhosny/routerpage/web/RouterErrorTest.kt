package io.github.engmohamedhosny.routerpage.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            "bad-response",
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

    @Test
    fun `main-frame load error prefers proxy errorFor lookup over generic WebView tunnel error`() {
        val fromProxy = RouterError.resolveMainFrameLoadError(-6) { "vpn-lockdown" }
        assertEquals("vpn-lockdown", fromProxy.code)
        assertTrue(fromProxy.explanation.contains("VPN", ignoreCase = true))

        val badResponse = RouterError.resolveMainFrameLoadError(-7) { "bad-response" }
        assertEquals("bad-response", badResponse.code)

        val fallback = RouterError.resolveMainFrameLoadError(-6) { null }
        assertEquals("unreachable", fallback.code)
    }

    @Test
    fun `main-frame HTTP error prefers header over errorFor and preserves ordinary router errors`() {
        var lookupCalled = false
        val fromHeader = RouterError.resolveMainFrameHttpError(mapOf("X-RouterPage-Error" to "bad-response")) {
            lookupCalled = true
            "timeout"
        }
        assertEquals("bad-response", fromHeader?.code)
        assertFalse("errorFor should not be queried when header is present", lookupCalled)

        val fromLookup = RouterError.resolveMainFrameHttpError(mapOf("Content-Type" to "text/plain")) { "no-lan-network" }
        assertEquals("no-lan-network", fromLookup?.code)

        val ordinaryRouter401 = RouterError.resolveMainFrameHttpError(mapOf("WWW-Authenticate" to "Basic")) { null }
        assertNull(ordinaryRouter401)
    }

    @Test
    fun `effectivePort defaults by scheme when port is unset`() {
        assertEquals(80, RouterError.effectivePort("http", -1))
        assertEquals(443, RouterError.effectivePort("https", -1))
        assertEquals(443, RouterError.effectivePort("HTTPS", 0))
        assertEquals(8443, RouterError.effectivePort("https", 8443))
        assertEquals(18080, RouterError.effectivePort("http", 18080))
    }

    @Test
    fun `broken-response WebView errors map to bad-response by name regardless of numeric code`() {
        val names = listOf(
            "net::ERR_CONTENT_LENGTH_MISMATCH",
            "net::ERR_INCOMPLETE_CHUNKED_ENCODING",
            "net::ERR_INVALID_CHUNKED_ENCODING",
            "net::ERR_INVALID_HTTP_RESPONSE",
            "net::ERR_INVALID_RESPONSE",
            "net::ERR_EMPTY_RESPONSE",
            "net::ERR_RESPONSE_HEADERS_TRUNCATED",
            "net::ERR_RESPONSE_HEADERS_TOO_BIG",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_LENGTH",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_LOCATION",
            "net::ERR_CONTENT_DECODING_FAILED",
        )
        for (name in names) {
            // Android WebView maps many of these to ERROR_IO (-7) or ERROR_UNKNOWN (-1).
            val mapped = RouterError.resolveMainFrameLoadError(-7, name) { null }
            assertEquals("expected bad-response for $name", "bad-response", mapped.code)
            assertEquals(name, mapped.netError)
            assertTrue(mapped.explanation.isNotBlank())
        }
    }

    @Test
    fun `resolveMainFrameLoadError preserves proxy code while carrying sanitized netError`() {
        val withProxy = RouterError.resolveMainFrameLoadError(-6, "net::ERR_TUNNEL_CONNECTION_FAILED") { "vpn-lockdown" }
        assertEquals("vpn-lockdown", withProxy.code)
        assertEquals("net::ERR_TUNNEL_CONNECTION_FAILED", withProxy.netError)

        val fallbackIo = RouterError.resolveMainFrameLoadError(-7, "net::ERR_CONNECTION_RESET") { null }
        assertEquals("io-error", fallbackIo.code)
        assertEquals("net::ERR_CONNECTION_RESET", fallbackIo.netError)

        // Malformed or host-containing descriptions never leak hosts/IPs/paths into netError.
        val noisy = RouterError.resolveMainFrameLoadError(
            -7,
            "net::ERR_CONTENT_LENGTH_MISMATCH while loading http://192.168.1.1/admin",
        ) { null }
        assertEquals("bad-response", noisy.code)
        assertEquals("net::ERR_CONTENT_LENGTH_MISMATCH", noisy.netError)

        val freeform = RouterError.resolveMainFrameLoadError(-6, "Could not connect to 192.168.1.1") { null }
        assertEquals("unreachable", freeform.code)
        assertNull(freeform.netError)
    }
}
