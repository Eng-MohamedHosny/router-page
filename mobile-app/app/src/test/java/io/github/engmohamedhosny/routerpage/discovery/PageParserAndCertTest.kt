package io.github.engmohamedhosny.routerpage.discovery

import io.github.engmohamedhosny.routerpage.mock.MockCert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

class PageParserAndCertTest {

    // ------------------------------------------------------------------ charset-odd pages (HG531)

    @Test
    fun `ISO-8859-1 header with raw GB2312 comments around ASCII HG531 title parses cleanly`() {
        // Real Huawei HG531 firmware mixes ISO-8859-1 headers with raw GB2312 Chinese comments.
        val gb2312Bytes = byteArrayOf(
            0xBB.toByte(), 0xAA.toByte(), // 华
            0xCE.toByte(), 0xAA.toByte(), // 为
            0xC2.toByte(), 0xB7.toByte(), // 路
            0xD3.toByte(), 0xC9.toByte(), // 由
            0xC6.toByte(), 0xF7.toByte(), // 器
        )
        val raw = ByteArrayOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=iso-8859-1\r\nServer: ATP-HTTPD\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            write("<html><head><!-- ".toByteArray(Charsets.ISO_8859_1))
            write(gb2312Bytes)
            write(" --><title>HG531 V1</title></head><body>".toByteArray(Charsets.ISO_8859_1))
            write(gb2312Bytes)
            write("</body></html>".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val parsed = PageParser.parseHttpBytes(raw)

        assertEquals(200, parsed.statusCode)
        assertEquals("HG531 V1", parsed.title)
        assertEquals("ATP-HTTPD", parsed.server)
        assertEquals("Huawei HG531", PageParser.guessModel(parsed.title, parsed.server))
    }

    @Test
    fun `raw GB2312 bytes inside title tag with ISO-8859-1 header still yield Huawei HG531 without crashing`() {
        val gb2312Huawei = byteArrayOf(
            0xBB.toByte(), 0xAA.toByte(), // 华
            0xCE.toByte(), 0xAA.toByte(), // 为
        )
        val raw = ByteArrayOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=iso-8859-1\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            write("<html><head><title>".toByteArray(Charsets.ISO_8859_1))
            write(gb2312Huawei)
            write(" HG531s</title></head></html>".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val parsed = PageParser.parseHttpBytes(raw)

        val title = requireNotNull(parsed.title)
        assertTrue("title should retain HG531s, got: $title", title.contains("HG531s"))
        assertFalse("no replacement char expected in title", '\uFFFD' in title)
        assertEquals("Huawei HG531s", PageParser.guessModel(title, parsed.server))
    }

    @Test
    fun `meta charset=gb2312 decodes Chinese title and guesses model`() {
        val gbCharset = runCatching { Charset.forName("GB18030") }.getOrNull()
        val chineseBytes = gbCharset?.let { "华为 HG531".toByteArray(it) }
            ?: byteArrayOf(0xBB.toByte(), 0xAA.toByte(), 0xCE.toByte(), 0xAA.toByte(), 0x20, 'H'.code.toByte(), 'G'.code.toByte(), '5'.code.toByte(), '3'.code.toByte(), '1'.code.toByte())

        val raw = ByteArrayOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            write("<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=gb2312\"><title>".toByteArray(Charsets.ISO_8859_1))
            write(chineseBytes)
            write("</title></head></html>".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val parsed = PageParser.parseHttpBytes(raw)
        if (gbCharset != null) {
            assertEquals("华为 HG531", parsed.title)
        }
        assertEquals("Huawei HG531", PageParser.guessModel(parsed.title, parsed.server))
    }

    @Test
    fun `raw high bytes and C1 control bytes in title are sanitized without crashing`() {
        val raw = ByteArrayOutputStream().apply {
            write("HTTP/1.0 200\nServer: mini_httpd\n\n".toByteArray(Charsets.ISO_8859_1))
            write("<TITLE>  \u0000".toByteArray(Charsets.ISO_8859_1))
            write(byteArrayOf(0x80.toByte(), 0x8F.toByte(), 0xFF.toByte()))
            write(" VMG3625-T50B &amp; More </TITLE>".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val parsed = PageParser.parseHttpBytes(raw)

        assertEquals(200, parsed.statusCode)
        assertEquals("mini_httpd", parsed.server)
        assertNotNull(parsed.title)
        assertTrue(parsed.title!!.contains("VMG3625-T50B & More"))
        assertEquals("Zyxel VMG3625-T50B", PageParser.guessModel(parsed.title, parsed.server))
    }

    // ------------------------------------------------------------------ model & vendor guessing

    @Test
    fun `Zyxel decorative generic title falls back to Zyxel router`() {
        val raw = (
            "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n\r\n" +
                "<html><head><title>.::Welcome to the Web-Based Configurator::.</title></head></html>"
            ).toByteArray(Charsets.UTF_8)

        val parsed = PageParser.parseHttpBytes(raw)

        assertEquals("Welcome to the Web-Based Configurator", parsed.title)
        assertEquals("Zyxel router", PageParser.guessModel(parsed.title, parsed.server))
    }

    @Test
    fun `chunked response with ZTE model and auth realm`() {
        val html = "<html><head><title>ZXHN H168N</title></head></html>"
        val chunked = "${html.length.toString(16)}\r\n$html\r\n0\r\n\r\n"
        val raw = (
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n$chunked"
            ).toByteArray(Charsets.ISO_8859_1)

        val parsed = PageParser.parseHttpBytes(raw)

        assertEquals("ZXHN H168N", parsed.title)
        assertEquals("ZTE ZXHN H168N", PageParser.guessModel(parsed.title, parsed.server))
    }

    @Test
    fun `cert subject mediarouter_home identifies Huawei router even when HTTP body is a 307 redirect`() {
        val raw = (
            "HTTP/1.1 307 Temporary Redirect\r\nLocation: https://192.168.1.250/\r\nContent-Length: 0\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        val parsed = PageParser.parseHttpBytes(raw)

        assertEquals(307, parsed.statusCode)
        assertNull(parsed.title)
        assertEquals(
            "Huawei router",
            PageParser.guessModel(parsed.title, parsed.server, certSubject = "CN=mediarouter.home"),
        )
    }

    @Test
    fun `401 WWW-Authenticate realm can identify router model when title is generic`() {
        val raw = (
            "HTTP/1.1 401 Unauthorized\r\n" +
                "WWW-Authenticate: Basic realm=\"TP-LINK Wireless Router TD-W8961N\"\r\n" +
                "Content-Length: 23\r\n\r\n" +
                "<title>401 Error</title>"
            ).toByteArray(Charsets.ISO_8859_1)
        val parsed = PageParser.parseHttpBytes(raw)

        assertEquals(401, parsed.statusCode)
        assertEquals("TP-LINK Wireless Router TD-W8961N", parsed.authRealm)
        assertEquals(
            "TP-Link TD-W8961N",
            PageParser.guessModel(parsed.title, parsed.server, authRealm = parsed.authRealm),
        )
    }

    // ------------------------------------------------------------------ certificate parsing

    @Test
    fun `CertParser extracts subject, issuer, expiry and SHA-256 from expired MockCert`() {
        val mockCert = MockCert.expired()
        // Evaluate on 2026-11-27 (after MockCert's 2026-07-09 expiry).
        val afterExpiry = mockCert.certificate.notAfter.time + 86_400_000L
        val summary = CertParser.parse(mockCert.certificate.encoded, nowMillis = afterExpiry)

        assertNotNull(summary)
        summary!!
        assertEquals("CN=mediarouter.home", summary.subject)
        assertEquals("CN=mediarouter.home", summary.issuer)
        assertEquals(mockCert.certificate.notBefore.time, summary.notBeforeMillis)
        assertEquals(mockCert.certificate.notAfter.time, summary.notAfterMillis)
        assertEquals(64, summary.sha256Hex.length)
        assertTrue(summary.isExpired)
        assertFalse(summary.isNotYetValid)
        assertTrue(summary.isSelfSigned)

        // Within validity window -> not expired.
        val duringValidity = mockCert.certificate.notBefore.time + 86_400_000L
        val validSummary = CertParser.parse(mockCert.certificate.encoded, nowMillis = duringValidity)!!
        assertFalse(validSummary.isExpired)
        assertFalse(validSummary.isNotYetValid)
    }

    @Test
    fun `CertParser returns null on empty or malformed DER instead of throwing`() {
        assertNull(CertParser.parse(ByteArray(0)))
        assertNull(CertParser.parse(byteArrayOf(0x01, 0x02, 0x03, 0x04)))
    }
}
