package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.RpLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RpLogRedactionTest {

    @Test
    fun `release event logging emits only coarse event code and never invokes detail`() {
        var detailCalled = false
        val releaseLine = RpLog.formatEvent(
            code = "ssl.proceed",
            detail = {
                detailCalled = true
                "https://192.168.1.250:443/admin/login TLS_RSA_WITH_AES_256_CBC_SHA realm='HG531' title='Login'"
            },
            isDebug = false,
        )
        assertEquals("ssl.proceed", releaseLine)
        assertFalse("detail lambda must not run in release", detailCalled)

        val debugLine = RpLog.formatEvent(
            code = "ssl.proceed",
            detail = { "https://192.168.1.250/login" },
            isDebug = true,
        )
        assertEquals("ssl.proceed: https://192.168.1.250/login", debugLine)
    }

    @Test
    fun `release event code sanitizes malformed codes`() {
        assertEquals("app.event", RpLog.formatEvent("bad code https://192.168.1.1", null, isDebug = false))
    }

    @Test
    fun `release info redaction strips hosts, IPs, URLs, paths, ciphers, realms and titles`() {
        val sensitiveInputs = listOf(
            "proxy listening on 127.0.0.1:45123" to "proxy.listening",
            "proxy override in place" to "proxy.override_ready",
            "407 for CONNECT (no credential)" to "proxy.407.connect",
            "CONNECT 192.168.1.250:443 mitm: upstream rung=1 TLS 1.1 TLS_RSA_WITH_AES_256_CBC_SHA rfc5746=false" to "proxy.connect.upstream_ok",
            "CONNECT content-autofill.googleapis.com:443 refused: public" to "proxy.connect.refused",
            "forward GET http://192.168.1.1/admin/status -> 200" to "proxy.forward.response",
            "forward GET http://192.168.1.1/admin/index.html: short body expected=1000 got=200" to "proxy.forward.short_body",
            "channel: https://192.168.1.1 result=verdict=ok" to "channel.event",
        )
        val forbiddenTokens = listOf(
            "127.0.0.1",
            "45123",
            "192.168.1.250",
            "192.168.1.1",
            "googleapis",
            "TLS_RSA",
            "AES_256",
            "/admin",
            "http://",
            "https://",
        )
        for ((input, expectedCode) in sensitiveInputs) {
            val redacted = RpLog.formatInfo(input, isDebug = false)
            assertNotNull("expected coarse code for $input", redacted)
            assertEquals(expectedCode, redacted)
            for (token in forbiddenTokens) {
                assertFalse("token '$token' leaked in '$redacted'", redacted!!.contains(token, ignoreCase = true))
            }
            // Debug keeps the original message verbatim.
            assertEquals(input, RpLog.formatInfo(input, isDebug = true))
        }
    }

    @Test
    fun `unrecognized freeform messages with realms or page titles are suppressed in release`() {
        val freeform = listOf(
            "auth challenge host='192.168.1.1' realm='TEData-Home-Router'",
            "title='HG531 V1 Home Gateway Admin'",
            "ssl error https://192.168.1.250:443/cgi-bin/login",
            "cipher TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
        )
        for (msg in freeform) {
            assertNull("unrecognized message should be suppressed in release: $msg", RpLog.formatInfo(msg, isDebug = false))
            assertTrue(RpLog.formatInfo(msg, isDebug = true) == msg)
        }
    }
}
