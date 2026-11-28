package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.discovery.CertSummary
import io.github.engmohamedhosny.routerpage.discovery.TlsSummary
import io.github.engmohamedhosny.routerpage.session.ShortBodyInfo
import io.github.engmohamedhosny.routerpage.web.RouterError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    @Test
    fun `sanitizedDiagnostics includes short body and typed netError without host, IP, path, or body`() {
        val info = DiagnosticsInfo(
            https = false,
            tls = null,
            signInOutcome = null,
            networkName = "wlan0",
            gateway = "192.168.1.1",
            vpn = false,
            webViewVersion = "134.0.6998.135",
            shortBody = ShortBodyInfo(expected = 1000L, got = 200L),
            error = RouterError(
                code = "bad-response",
                explanation = "Router 192.168.1.1/cgi-bin/login sent <html>secret body</html>",
                netError = "net::ERR_CONTENT_LENGTH_MISMATCH",
            ),
        )

        val rows = diagnosticsRows(info).associate { it.label to it.value }
        assertEquals("expected 1000, got 200", rows["Short body"])
        assertEquals("bad-response (net::ERR_CONTENT_LENGTH_MISMATCH)", rows["Error"])

        val copied = sanitizedDiagnostics(info, "0.1.0", "16")
        assertTrue(copied, "Short body: expected 1000, got 200" in copied)
        assertTrue(copied, "Error: bad-response (net::ERR_CONTENT_LENGTH_MISMATCH)" in copied)

        for (forbidden in listOf("192.168.1.1", "/cgi-bin", "secret body", "<html>")) {
            assertFalse("forbidden token '$forbidden' leaked in:\n$copied", forbidden in copied)
        }
    }

    @Test
    fun `sanitizedDiagnostics strips host and IP even from cert subject, gateway, and noisy error fields`() {
        val info = DiagnosticsInfo(
            https = true,
            tls = TlsSummary(
                version = "TLS 1.0",
                cipherSuite = "TLS_RSA_WITH_AES_256_CBC_SHA",
                secureRenegotiation = false,
                cert = CertSummary("CN=zte-h168n.lan", "CN=zte-h168n.lan", 0, 1, "ab", true, false, true),
            ),
            signInOutcome = "failed",
            networkName = "wlan0",
            gateway = "192.168.1.1",
            vpn = false,
            webViewVersion = "134.0.1",
            shortBody = ShortBodyInfo(expected = 4096L, got = 128L),
            error = RouterError(
                code = "bad-response",
                explanation = "http://zte-h168n.lan/index.html",
                netError = "net::ERR_INCOMPLETE_CHUNKED_ENCODING at http://zte-h168n.lan/index.html",
            ),
        )

        val copied = sanitizedDiagnostics(info, "0.1.0", "16")
        assertTrue(copied, "Short body: expected 4096, got 128" in copied)
        assertTrue(copied, "Error: bad-response (net::ERR_INCOMPLETE_CHUNKED_ENCODING)" in copied)
        for (forbidden in listOf("192.168.1.1", "zte-h168n.lan", "/index.html", "http://")) {
            assertFalse("forbidden token '$forbidden' leaked in:\n$copied", forbidden in copied)
        }
    }

    @Test
    fun `error row omits parentheses when netError is absent or unsafe`() {
        val info = DiagnosticsInfo(
            https = false,
            tls = null,
            signInOutcome = null,
            networkName = "wlan0",
            gateway = "192.168.1.1",
            vpn = false,
            webViewVersion = "134.0.1",
            error = RouterError(
                code = "bad-response",
                explanation = "malformed",
                netError = "host 192.168.1.1 reset connection",
            ),
        )

        val copied = sanitizedDiagnostics(info, "0.1.0", "16")
        assertTrue(copied, "Error: bad-response" in copied)
        assertFalse(copied, "192.168.1.1" in copied)
        assertFalse(copied, "Error: bad-response (" in copied)
    }
}
