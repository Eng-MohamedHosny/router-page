package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.Reply
import io.github.engmohamedhosny.routerpage.mock.readReply
import io.github.engmohamedhosny.routerpage.mock.send
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.Socket

/**
 * The mock-router cases of plan §13 through the whole proxy: forwarded over plain http, and the
 * WebSocket through both kinds of tunnel.
 */
class MockSuiteTest {

    private val router = MockRouter()
    private val client = ProxyClient()

    @After
    fun tearDown() {
        client.close()
        router.close()
    }

    private fun fetch(path: String, method: String = "GET", headers: String = "", body: String = ""): Reply =
        client.forward(method, "http://127.0.0.1:${router.ports.http}$path", headers, body)

    @Test
    fun chunked() {
        val reply = fetch("/chunked")

        assertEquals("chunked", reply.head.first("Transfer-Encoding"))
        assertEquals(MockRouter.CHUNKED_BODY, reply.body)
    }

    @Test
    fun `until close`() {
        assertEquals("<p>until close</p>", fetch("/eof").body)
    }

    @Test
    fun `HEAD, 204 and 304`() {
        val head = fetch("/head", "HEAD")
        assertEquals("12", head.head.first("Content-Length"))
        assertEquals("", head.body)

        assertEquals("HTTP/1.1 204 No Content", fetch("/no-content").status)
        val notModified = fetch("/not-modified")
        assertEquals("HTTP/1.1 304 Not Modified", notModified.status)
        assertEquals("\"v1\"", notModified.head.first("ETag"))
        assertEquals("", notModified.body)
    }

    @Test
    fun `malformed headers`() {
        val tolerated = fetch("/malformed")
        assertEquals("mini", tolerated.head.first("Server"))
        assertEquals("one two", tolerated.head.first("X-Folded"))
        assertEquals("ok", tolerated.decodedBody)

        assertEquals("bad-response", fetch("/bad-length").head.first(ProxyError.HEADER))
    }

    @Test
    fun `Basic 401 and the answer pass through untouched`() {
        val challenge = fetch("/login-basic")
        assertEquals("HTTP/1.1 401 Unauthorized", challenge.status)
        assertEquals("Basic realm=\"Mock Router\"", challenge.head.first("WWW-Authenticate"))
        assertNull("the router's 401 is not the proxy's", challenge.head.first("Proxy-Authenticate"))
        assertNull(challenge.head.first(ProxyError.HEADER))
        assertTrue("plain-http 401 self-registers the auth gate (plan §18)", client.proxy.isAuthGated("127.0.0.1"))

        // Once the session authorizes the host, the credential passes through untouched.
        client.proxy.armAuth("127.0.0.1")
        val answered = fetch("/login-basic", headers = "Authorization: Basic cm9vdDpyb290\r\n")
        assertEquals("Basic cm9vdDpyb290", answered.decodedBody)
    }

    @Test
    fun `Digest 401 and the answer pass through untouched`() {
        val challenge = fetch("/login-digest")
        assertEquals(MockRouter.DIGEST_CHALLENGE, challenge.head.first("WWW-Authenticate"))
        assertTrue("plain-http Digest 401 self-registers the auth gate (plan §18)", client.proxy.isAuthGated("127.0.0.1"))

        client.proxy.armAuth("127.0.0.1")
        val digest = "Digest username=\"admin\", realm=\"Mock Router\", nonce=\"n-1\", uri=\"/login-digest\", " +
            "qop=auth, nc=00000001, cnonce=\"c\", response=\"0123456789abcdef0123456789abcdef\""
        assertEquals(digest, fetch("/login-digest", headers = "Authorization: $digest\r\n").decodedBody)
    }

    @Test
    fun `GET attachment arrives byte for byte`() {
        val reply = fetch("/download")

        assertEquals("attachment; filename=\"config.bin\"", reply.head.first("Content-Disposition"))
        assertEquals(MockRouter.ATTACHMENT, reply.body)
    }

    @Test
    fun `POST attachment`() {
        val form = "csrf=1&action=backup"

        val reply = fetch(
            "/export", "POST",
            "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${form.length}\r\n", form,
        )

        assertEquals("attachment; filename=\"config.bin\"", reply.head.first("Content-Disposition"))
        assertEquals("exported:$form", reply.body)
        assertEquals(form, router.requests.single().body)
    }

    @Test
    fun `a WebSocket through a raw pipe`() {
        client.tunnel("127.0.0.1:${router.ports.http}").use { echoOverWebSocket(it) }
    }

    @Test
    fun `a WebSocket inside a TLS tunnel`() {
        client.tls("127.0.0.1", router.ports.tls).use { echoOverWebSocket(it) }
    }

    private fun echoOverWebSocket(socket: Socket) {
        socket.send(
            "GET /ws HTTP/1.1\r\nHost: r\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n",
        )
        val input = BufferedInputStream(socket.getInputStream())
        val head = HttpHead.read(input)!!
        assertEquals("HTTP/1.1 101 Switching Protocols", head.startLine)
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", head.first("Sec-WebSocket-Accept"))

        for (message in listOf("hi", "again")) {
            sendText(socket, message)
            assertEquals("echo:$message", readText(input))
        }
    }

    /** One short masked text frame, as a browser sends it. */
    private fun sendText(socket: Socket, text: String) {
        val mask = byteArrayOf(1, 2, 3, 4)
        val payload = text.toByteArray()
        val masked = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        socket.getOutputStream().write(byteArrayOf(0x81.toByte(), (0x80 or payload.size).toByte()) + mask + masked)
        socket.getOutputStream().flush()
    }

    private fun readText(input: InputStream): String {
        val data = DataInputStream(input)
        assertTrue(data.read() == 0x81)
        return String(ByteArray(data.read()).also(data::readFully))
    }

    @Test
    fun `a request the proxy cannot frame never reaches the router`() {
        val reply = fetch("/export", "POST", "Content-Length: nope\r\n")

        assertEquals("HTTP/1.1 400 Bad Request", reply.status)
        assertTrue(router.requests.isEmpty())
    }
}
