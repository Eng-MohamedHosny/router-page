package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.Reply
import io.github.engmohamedhosny.routerpage.mock.readReply
import io.github.engmohamedhosny.routerpage.mock.send
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

class SignInPinTest {

    private val router = MockRouter()
    private val upstreams = CopyOnWriteArrayList<UpstreamTlsInfo>()
    private val client = ProxyClient(
        listener = object : ProxyListener {
            override fun onUpstreamTls(info: UpstreamTlsInfo) {
                upstreams += info
            }
        },
    )
    private val pin = client.proxy.signInPin

    private val right = MessageDigest.getInstance("SHA-256").digest(router.cert.certificate.encoded)
    private val wrong = ByteArray(32) { 7 }

    @After
    fun tearDown() {
        client.close()
        router.close()
    }

    private fun get(port: Int = router.ports.tls): Reply = client.tls("127.0.0.1", port).use { tls ->
        tls.send("GET /xhr HTTP/1.1\r\nHost: r\r\nConnection: close\r\n\r\n")
        readReply(tls)
    }

    private fun assertRefused(reply: Reply) {
        assertEquals("HTTP/1.1 502 Bad Gateway", reply.status)
        assertEquals("pin-mismatch", reply.head.first(ProxyError.HEADER))
    }

    @Test
    fun `the pinned certificate passes and any other is refused`() {
        pin.arm("127.0.0.1", router.ports.tls, right)
        assertEquals("xhr-ok", get().body)

        pin.arm("127.0.0.1", router.ports.tls, wrong)
        assertRefused(get())
        assertEquals(ProxyError.PIN_MISMATCH, client.proxy.lastFailure("127.0.0.1", router.ports.tls)?.error)
        assertEquals("nothing is sent to a mismatching router", 1, router.requests.size)

        pin.disarm("127.0.0.1", router.ports.tls)
        assertEquals("xhr-ok", get().body)
    }

    @Test
    fun `the handshake report carries what a pin needs`() {
        get()

        val info = upstreams.single()
        assertEquals("127.0.0.1", info.address.hostAddress)
        assertEquals(router.ports.tls, info.port)
        assertEquals("TLS 1.0", info.version)
        assertArrayEquals(right, info.certificateSha256)
    }

    @Test
    fun `a pin only concerns its own port`() {
        pin.arm("127.0.0.1", router.ports.tripleDes, wrong)

        assertEquals("xhr-ok", get().body)
    }

    @Test
    fun `plaintext to a pinned port is refused, forwarded or tunnelled`() {
        pin.arm("127.0.0.1", router.ports.http, right)

        val forwarded = client.forward("POST", "http://127.0.0.1:${router.ports.http}/login", "Content-Length: 2\r\n", "pw")
        val tunnelled = client.tunnel("127.0.0.1:${router.ports.http}").use { socket ->
            socket.send("GET /ws HTTP/1.1\r\n\r\n")
            readReply(socket)
        }

        assertRefused(forwarded)
        assertRefused(tunnelled)
        assertTrue(router.requests.isEmpty())
    }

    private fun openTunnel(): Socket = client.tls("127.0.0.1", router.ports.tls).also { tls ->
        // Keep-alive, and wait for the answer so the upstream is certainly up.
        tls.send("GET /xhr HTTP/1.1\r\nHost: r\r\n\r\n")
        readUntil(tls, "xhr-ok")
    }

    private fun readUntil(socket: Socket, marker: String) {
        val seen = StringBuilder()
        while (!seen.endsWith(marker)) {
            val b = socket.getInputStream().read()
            if (b < 0) throw IOException("closed")
            seen.append(b.toChar())
        }
    }

    @Test
    fun `arming cuts an open tunnel to another certificate`() {
        openTunnel().use { tunnel ->
            pin.arm("127.0.0.1", router.ports.tls, wrong)

            // Chromium would reuse this tunnel for the credentials: it must be gone.
            assertThrows(IOException::class.java) {
                tunnel.send("POST /xhr HTTP/1.1\r\nHost: r\r\nContent-Length: 2\r\n\r\npw")
                readUntil(tunnel, "xhr-ok")
            }
        }
        assertEquals(1, router.requests.size)
    }

    @Test
    fun `arming keeps an open tunnel with the pinned certificate`() {
        openTunnel().use { tunnel ->
            pin.arm("127.0.0.1", router.ports.tls, right)

            tunnel.send("GET /xhr HTTP/1.1\r\nHost: r\r\n\r\n")
            readUntil(tunnel, "xhr-ok")
        }
    }

    @Test
    fun `disarmAll forgets every pin`() {
        pin.arm("127.0.0.1", router.ports.tls, wrong)

        pin.disarmAll()

        assertEquals("xhr-ok", get().body)
    }

    @Test
    fun `only IP literals and whole hashes can be armed`() {
        assertThrows(IllegalArgumentException::class.java) { pin.arm("router.home", 443, right) }
        assertThrows(IllegalArgumentException::class.java) { pin.arm("999.1.1.1", 443, right) }
        assertThrows(IllegalArgumentException::class.java) { pin.arm("192.168.1.1", 443, ByteArray(20)) }
        pin.arm("[fd00::1]", 443, right)
    }
}
