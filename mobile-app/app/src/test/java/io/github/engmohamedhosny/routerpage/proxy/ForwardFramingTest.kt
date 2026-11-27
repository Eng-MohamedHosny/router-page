package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.Reply
import io.github.engmohamedhosny.routerpage.mock.ScriptedServer
import io.github.engmohamedhosny.routerpage.mock.send
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.InputStream

/** One test per forwarding rule of plan §3.2, byte for byte against a scripted router. */
class ForwardFramingTest {

    private val client = ProxyClient()
    private val servers = ArrayList<ScriptedServer>()

    @After
    fun tearDown() {
        client.close()
        servers.forEach { it.close() }
    }

    private fun replying(response: String) = ScriptedServer.replying(response).also { servers += it }

    private fun scripted(script: ScriptedServer.(InputStream, java.io.OutputStream) -> Unit) =
        ScriptedServer(script).also { servers += it }

    private fun get(response: String, method: String = "GET"): Reply =
        client.forward(method, "${replying(response).url}/page")

    private fun assertBadResponse(reply: Reply) {
        assertEquals("HTTP/1.1 502 Bad Gateway", reply.status)
        assertEquals("bad-response", reply.head.first(ProxyError.HEADER))
    }

    private fun read(input: InputStream, count: Int): String {
        val bytes = ByteArray(count)
        var done = 0
        while (done < count) {
            val n = input.read(bytes, done, count - done)
            check(n >= 0) { "short body" }
            done += n
        }
        return String(bytes, Charsets.ISO_8859_1)
    }

    @Test
    fun `header bytes are ISO-8859-1 in both directions, never re-encoded`() {
        val server = replying("HTTP/1.1 200 OK\r\nX-Name: café ÿ\r\nContent-Length: 0\r\n\r\n")

        val reply = client.forward("GET", "${server.url}/", "X-Sent: é\u0080\r\n")

        assertEquals("café ÿ", reply.head.first("X-Name"))
        assertTrue(server.received().contains("X-Sent: é\u0080\r\n"))
    }

    @Test
    fun `hop-by-hop request headers and the ones named in Connection are stripped`() {
        val server = replying("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")

        client.forward(
            "GET", "${server.url}/",
            "Connection: keep-alive, X-Named\r\nKeep-Alive: 300\r\nProxy-Connection: keep-alive\r\n" +
                "TE: trailers\r\nUpgrade: h2c\r\nTrailer: X-T\r\nX-Named: 1\r\nX-Kept: 2\r\n",
        )

        val sent = server.received().lines().filter { it.isNotBlank() }.map { it.substringBefore(':') }
        assertEquals(listOf("Host", "X-Kept", "Connection"), sent.drop(1))
    }

    @Test
    fun `hop-by-hop response headers and the ones named in Connection are stripped`() {
        val reply = get(
            "HTTP/1.1 200 OK\r\nConnection: X-Named\r\nKeep-Alive: timeout=5\r\nProxy-Authenticate: Basic\r\n" +
                "Upgrade: h2c\r\nX-Named: 1\r\nX-Kept: 2\r\nContent-Length: 2\r\n\r\nok",
        )

        assertEquals(listOf("X-Kept", "Content-Length", "Connection"), reply.head.headers.map { it.name })
        assertEquals("close", reply.head.first("Connection"))
        assertEquals("ok", reply.body)
    }

    @Test
    fun `multi-value headers are all kept, in order`() {
        val reply = get(
            "HTTP/1.1 401 Unauthorized\r\nSet-Cookie: a=1; path=/\r\nWWW-Authenticate: Digest realm=\"r\"\r\n" +
                "Set-Cookie: b=2\r\nWWW-Authenticate: Basic realm=\"r\"\r\nContent-Length: 0\r\n\r\n",
        )

        assertEquals(listOf("a=1; path=/", "b=2"), reply.head.all("Set-Cookie"))
        assertEquals(listOf("Digest realm=\"r\"", "Basic realm=\"r\""), reply.head.all("WWW-Authenticate"))
    }

    @Test
    fun `a Content-Length request body is forwarded exactly`() {
        val server = scripted { input, output ->
            val head = head(input)
            record(read(input, head.first("Content-Length")!!.toInt()))
            output.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".toByteArray())
        }

        client.forward("POST", "${server.url}/login", "Content-Length: 11\r\n", "user=a&p=é!")

        assertTrue(server.received().contains("Content-Length: 11\r\n"))
        assertEquals("user=a&p=é!", server.received())
    }

    @Test
    fun `an empty POST keeps its Content-Length of zero`() {
        val server = replying("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")

        client.forward("POST", "${server.url}/apply", "Content-Length: 0\r\n")

        assertTrue(server.received().contains("Content-Length: 0\r\n"))
    }

    @Test
    fun `a chunked request body keeps its framing, extensions and trailers`() {
        val body = "4;x=1\r\nWiki\r\n5\r\npedia\r\n0\r\nX-Sum: 9\r\n\r\n"
        val server = scripted { input, output ->
            head(input)
            record(read(input, body.length))
            output.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".toByteArray())
        }

        val reply = client.forward(
            "POST", "${server.url}/upload",
            "Transfer-Encoding: chunked\r\nTrailer: X-Sum\r\nContent-Length: 999\r\n", body,
        )

        assertEquals("HTTP/1.1 200 OK", reply.status)
        val head = server.received()
        assertTrue(head, "Transfer-Encoding: chunked\r\n" in head && "Trailer: X-Sum\r\n" in head)
        assertFalse("a Content-Length next to chunked must go", "Content-Length" in head)
        assertEquals(body, server.received())
    }

    @Test
    fun `Expect 100-continue is answered by the proxy and not sent to the router`() {
        val server = scripted { input, output ->
            head(input)
            record(read(input, 5))
            output.write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\ndone".toByteArray())
        }
        client.open().use { socket ->
            socket.send(
                "POST ${server.url}/ HTTP/1.1\r\n${client.auth}Content-Length: 5\r\nExpect: 100-continue\r\n\r\n",
            )
            // The body is only sent once the proxy says so.
            val input = BufferedInputStream(socket.getInputStream())
            assertEquals("HTTP/1.1 100 Continue", HttpHead.read(input)!!.startLine)
            socket.send("hello")

            assertEquals("HTTP/1.1 200 OK", HttpHead.read(input)!!.startLine)
            assertEquals("done", input.readBytes().toString(Charsets.ISO_8859_1))
        }
        assertFalse("Expect" in server.received())
        assertEquals("hello", server.received())
    }

    @Test
    fun `conflicting or unreadable request lengths are refused before the router sees anything`() {
        val server = replying("HTTP/1.1 200 OK\r\n\r\n")
        for (headers in listOf(
            "Content-Length: 1\r\nContent-Length: 2\r\n",
            "Content-Length: -1\r\n",
            "Transfer-Encoding: gzip\r\n",
        )) {
            assertEquals(headers, "HTTP/1.1 400 Bad Request", client.forward("POST", "${server.url}/", headers).status)
        }
        assertEquals(0, server.connections)
    }

    @Test
    fun `a HEAD response has no body but keeps its Content-Length`() {
        val reply = get("HTTP/1.1 200 OK\r\nContent-Length: 1234\r\n\r\n", method = "HEAD")

        assertEquals("1234", reply.head.first("Content-Length"))
        assertEquals("", reply.body)
    }

    @Test
    fun `204 has no body and no Content-Length, whatever follows`() {
        val reply = get("HTTP/1.1 204 No Content\r\nContent-Length: 4\r\n\r\njunk")

        assertEquals("HTTP/1.1 204 No Content", reply.status)
        assertNull(reply.head.first("Content-Length"))
        assertEquals("", reply.body)
    }

    @Test
    fun `304 has no body`() {
        val reply = get("HTTP/1.1 304 Not Modified\r\nContent-Length: 4\r\nETag: \"x\"\r\n\r\njunk")

        assertEquals("4", reply.head.first("Content-Length"))
        assertEquals("", reply.body)
    }

    @Test
    fun `interim 1xx responses pass through before the final one`() {
        val reply = get("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok")

        assertEquals("HTTP/1.1 100 Continue", reply.status)
        assertEquals("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok", reply.body)
    }

    @Test
    fun `an unasked 101 is not relayed`() {
        assertBadResponse(get("HTTP/1.1 101 Switching Protocols\r\nUpgrade: x\r\n\r\n"))
    }

    @Test
    fun `a Content-Length body ends exactly there`() {
        val reply = get("HTTP/1.1 200 OK\r\nContent-Length: 3\r\nContent-Length: 3\r\n\r\nabcEXTRA")

        assertEquals(listOf("3"), reply.head.all("Content-Length"))
        assertEquals("abc", reply.body)
    }

    @Test
    fun `chunked passes through faithfully, extensions and trailers included`() {
        val body = "4;name=v\r\nWiki\r\nA\r\n0123456789\r\n0;last\r\nX-Sum: 9\r\nX-More: 1\r\n\r\n"

        val reply = get(
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nTrailer: X-Sum\r\nContent-Length: 1\r\n\r\n$body",
        )

        assertEquals("chunked", reply.head.first("Transfer-Encoding"))
        assertEquals("X-Sum", reply.head.first("Trailer"))
        assertNull(reply.head.first("Content-Length"))
        assertEquals(body, reply.body)
    }

    @Test
    fun `chunked with bare LF line endings is normalised`() {
        val reply = get("HTTP/1.1 200 OK\nTransfer-Encoding: Chunked\n\n2\nok\n0\n\n")

        assertEquals("2\r\nok\r\n0\r\n\r\n", reply.body)
    }

    @Test
    fun `a broken chunk size ends the response instead of passing garbage`() {
        val reply = get("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2\r\nok\r\nzz\r\nhidden\r\n")

        // No terminating chunk, so the WebView knows the body is incomplete.
        assertEquals("2\r\nok\r\n", reply.body)
    }

    @Test
    fun `without a length the body runs until the router closes`() {
        val reply = get("HTTP/1.0 200 OK\r\nContent-Type: text/html\r\n\r\n<html>whole page</html>")

        assertEquals("HTTP/1.1 200 OK", reply.status)
        assertNull(reply.head.first("Content-Length"))
        assertEquals("<html>whole page</html>", reply.body)
    }

    @Test
    fun `an identity transfer coding is ignored`() {
        val reply = get("HTTP/1.1 200 OK\r\nTransfer-Encoding: identity\r\nContent-Length: 2\r\n\r\nokEXTRA")

        assertNull(reply.head.first("Transfer-Encoding"))
        assertEquals("ok", reply.body)
    }

    @Test
    fun `quirky but readable heads are tolerated`() {
        val reply = get(
            "\r\nHTTP/1.1   200\nthis is not a header\n: nameless\nContent-Type : text/html\n" +
                "X-Folded: a\n\tb\nX-Cr: a\rb\nContent-Length:  2 \n\nok",
        )

        assertEquals("HTTP/1.1 200 ", reply.status)
        assertEquals("text/html", reply.head.first("Content-Type"))
        assertEquals("a b", reply.head.first("X-Folded"))
        assertEquals("a b", reply.head.first("X-Cr"))
        assertEquals("ok", reply.body)
    }

    @Test
    fun `a head that cannot be trusted is a clean 502`() {
        assertBadResponse(get("<html>no status line</html>\r\n\r\n"))
        assertBadResponse(get("HTTP/1.1 OK\r\n\r\n"))
        assertBadResponse(get("HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nab"))
        assertBadResponse(get("HTTP/1.1 200 OK\r\nContent-Length: two\r\n\r\nab"))
        assertBadResponse(get("HTTP/1.1 200 OK\r\nX: ${"a".repeat(70_000)}\r\n\r\n"))
        assertBadResponse(get("HTTP/1.1 200 OK\r\nCont"))
        assertBadResponse(get(""))
    }

    @Test
    fun `a router cannot challenge for the proxy credential or forge the error header`() {
        assertBadResponse(get("HTTP/1.1 407 Proxy Authentication Required\r\nContent-Length: 0\r\n\r\n"))

        val reply = get("HTTP/1.1 200 OK\r\nX-RouterPage-Error: pin-mismatch\r\nContent-Length: 0\r\n\r\n")
        assertNull(reply.head.first(ProxyError.HEADER))
    }

    @Test
    fun `redirects are never followed`() {
        val server = replying("HTTP/1.1 301 Moved\r\nLocation: /next\r\nContent-Length: 0\r\n\r\n")

        val reply = client.forward("GET", "${server.url}/")

        assertEquals("HTTP/1.1 301 Moved", reply.status)
        assertEquals("/next", reply.head.first("Location"))
        assertEquals(1, server.connections)
    }

    @Test
    fun `characters Chromium leaves unescaped reach the router as sent`() {
        val server = replying("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")

        client.forward("GET", "${server.url}/cgi-bin/x?a=1|2&b={c}^`%zz#fragment")

        assertTrue(server.received().startsWith("GET /cgi-bin/x?a=1|2&b={c}^`%zz HTTP/1.1\r\n"))
    }

    @Test
    fun `absolute targets are split without java net URI`() {
        assertEquals(ForwardTarget("my_router", 80, "/"), HttpFraming.parseTarget("http://My_Router"))
        assertEquals(ForwardTarget("fd00::1", 8080, "/?q=1"), HttpFraming.parseTarget("HTTP://[fd00::1]:8080?q=1"))
        assertEquals(ForwardTarget("192.168.1.1", 80, "/a@b"), HttpFraming.parseTarget("http://u:p@192.168.1.1/a@b"))
        assertNull(HttpFraming.parseTarget("https://192.168.1.1/"))
        assertNull(HttpFraming.parseTarget("/relative"))
        assertNull(HttpFraming.parseTarget("http:///nohost"))
    }
}
