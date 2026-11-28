package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.LegacyRouterTlsServer
import io.github.engmohamedhosny.routerpage.mock.MockCert
import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.MockSignIn
import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.ScriptedServer
import io.github.engmohamedhosny.routerpage.mock.SignInMock
import io.github.engmohamedhosny.routerpage.mock.SignInMocks
import io.github.engmohamedhosny.routerpage.mock.readReply
import io.github.engmohamedhosny.routerpage.mock.send
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.TlsServerProtocol
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * JVM tests for the proxy-side HTTP auth cache gate (plan §18):
 * canonical hosts, strip rules, forward-path self-registration, gated HTTPS keep-alive/pipelining,
 * mid-connection arming, Upgrade/101 handoff, closeTunnels, fast path, and log hygiene.
 */
class AuthGateTest {

    private val closeables = ArrayList<Closeable>()

    private fun <T : Closeable> track(item: T): T = item.also { closeables += it }

    @After
    fun tearDown() {
        closeables.reversed().forEach { runCatching { it.close() } }
    }

    private fun basicHeader(user: String = MockSignIn.USER, password: String = MockSignIn.PASSWORD): String =
        "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())

    private fun readOneResponse(input: BufferedInputStream): Pair<HttpHead, String> {
        val head = HttpHead.read(input) ?: throw IOException("closed without response")
        val len = head.first("Content-Length")?.toIntOrNull() ?: 0
        val bytes = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(bytes, off, len - off)
            if (n < 0) throw IOException("truncated body")
            off += n
        }
        return head to String(bytes, Charsets.ISO_8859_1)
    }

    /** A minimal scripted TLS 1.0 server so tests can inspect exact decrypted bytes from the proxy. */
    private inner class ScriptedTlsServer(
        private val script: (BufferedInputStream, OutputStream, Socket) -> Unit,
    ) : Closeable {
        private val cert = MockCert.expired()
        private val crypto = LegacyRouterTlsServer.crypto()
        private val server = ServerSocket(0, 10, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        private val sockets = CopyOnWriteArrayList<Socket>()

        val port: Int get() = server.localPort

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    sockets += socket
                    thread(isDaemon = true) {
                        try {
                            val proto = TlsServerProtocol(socket.getInputStream(), socket.getOutputStream())
                            proto.accept(LegacyRouterTlsServer(crypto, cert, CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA))
                            script(BufferedInputStream(proto.inputStream), proto.outputStream, socket)
                            runCatching { proto.close() }
                        } catch (_: Exception) {
                            // connection ended
                        } finally {
                            socket.closeQuietly()
                        }
                    }
                }
            }
        }

        override fun close() {
            runCatching { server.close() }
            sockets.forEach { it.closeQuietly() }
        }
    }

    private fun closedWithin(socket: Socket, millis: Int): Boolean {
        socket.soTimeout = millis
        return try {
            val buf = ByteArray(1024)
            while (socket.getInputStream().read(buf) >= 0) {
                // drain any already-buffered bytes until EOF
            }
            true
        } catch (_: SocketTimeoutException) {
            false
        } catch (_: IOException) {
            true
        }
    }

    // --- 1. Canonical host & ProxyServer API state machine ---

    @Test
    fun `canonical host normalises port, IPv6 brackets, trailing dot and case`() {
        assertEquals("192.168.1.1", canonicalAuthHost("192.168.1.1"))
        assertEquals("192.168.1.1", canonicalAuthHost("192.168.1.1:8080"))
        assertEquals("192.168.1.1", canonicalAuthHost("  192.168.1.1:443  "))
        assertEquals("fe80::1", canonicalAuthHost("[fe80::1]"))
        assertEquals("fe80::1", canonicalAuthHost("[FE80::1]:8443"))
        assertEquals("fe80::1", canonicalAuthHost("FE80::1"))
        assertEquals("fd00::1", canonicalAuthHost("[FD00::1]"))
        assertEquals("router.home", canonicalAuthHost("Router.Home.:8080"))
        assertEquals("router.home", canonicalAuthHost("ROUTER.HOME"))
        assertEquals("", canonicalAuthHost("   "))
    }

    @Test
    fun `ProxyServer auth gate API honours canonical host equivalence`() {
        val client = track(ProxyClient())
        val proxy = client.proxy

        assertFalse(proxy.isAuthGated("192.168.1.1"))
        assertFalse(proxy.isAuthGated(""))

        proxy.noteAuthChallenge("192.168.1.1:8080")
        assertTrue(proxy.isAuthGated("192.168.1.1"))
        assertTrue(proxy.isAuthGated("192.168.1.1:443"))
        assertTrue(proxy.isAuthGated("192.168.1.1:80"))

        proxy.armAuth("192.168.1.1:443")
        assertFalse(proxy.isAuthGated("192.168.1.1"))
        assertFalse(proxy.isAuthGated("192.168.1.1:8080"))

        proxy.disarmAuth("192.168.1.1")
        assertTrue(proxy.isAuthGated("192.168.1.1:8443"))

        proxy.noteAuthChallenge("[FE80::1]:8443")
        assertTrue(proxy.isAuthGated("fe80::1"))
        assertTrue(proxy.isAuthGated("[fe80::1]"))
        proxy.armAuth("fe80::1")
        assertFalse(proxy.isAuthGated("[FE80::1]:443"))

        proxy.noteAuthChallenge("Router.Home.:8080")
        assertTrue(proxy.isAuthGated("router.home"))
    }

    // --- 2. Strip rules & WWW-Authenticate parsing ---

    @Test
    fun `strip rules drop Basic and Digest in any case or whitespace and keep all other schemes`() {
        val stripped = listOf(
            "Basic dXNlcjpwYXNz",
            "BASIC dXNlcjpwYXNz",
            "basic dXNlcjpwYXNz",
            "  bAsIc\tdXNlcjpwYXNz",
            "\tBasic   dXNlcjpwYXNz",
            "Basic",
            "Digest username=\"admin\", realm=\"r\", nonce=\"n\", uri=\"/\", response=\"00\"",
            "  DIGEST\tusername=\"admin\"",
            "digest realm=\"r\"",
        )
        for (value in stripped) {
            assertTrue("expected stripped: '$value'", AuthGate.isGatedAuthScheme(value))
        }

        val kept = listOf(
            "Bearer eyJhbGciOiJIUzI1NiJ9.abc.def",
            "NTLM TlRMTVNTUAABAAAAB4IIogAAAAAAAAAAAAAAAAAAAAAFASgKAAAADw==",
            "Negotiate YII...",
            "CustomScheme secret-token",
            "BasicAuth xyz",
            "Digest2 xyz",
            "",
            "   ",
        )
        for (value in kept) {
            assertFalse("expected kept: '$value'", AuthGate.isGatedAuthScheme(value))
        }
    }

    @Test
    fun `WWW-Authenticate parser detects Basic and Digest without false positives in quoted params`() {
        fun has(vararg values: String) = AuthGate.hasGatedChallenge(
            HttpHead("HTTP/1.1 401 Unauthorized", values.map { Header("WWW-Authenticate", it) }),
        )

        assertTrue(has("Basic realm=\"Router\""))
        assertTrue(has("  basic  realm=\"Router\""))
        assertTrue(has("Digest realm=\"Router\", qop=\"auth\", nonce=\"123\""))
        assertTrue(has("NTLM, Basic realm=\"Router\""))
        assertTrue(has("Negotiate, DIGEST realm=\"a, b\", nonce=\"n\""))
        assertTrue(has("NTLM", "Basic realm=\"Router\""))
        assertFalse(has("NTLM"))
        assertFalse(has("Bearer realm=\"Basic\", error=\"Digest\""))
        assertFalse(has("Custom realm=\"foo, Basic bar\""))
    }

    // --- 3. Forward path (plain HTTP) ---

    @Test
    fun `forward path strips Basic and Digest when gated and keeps Bearer, NTLM and custom across multiple headers`() {
        val server = track(ScriptedServer.replying("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok"))
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1:${server.port}")

        val reply = client.forward(
            "GET",
            "${server.url}/status",
            headers = "Authorization:   bAsIc\tdXNlcjpwYXNz\r\n" +
                "authorization: DIGEST username=\"a\", realm=\"r\"\r\n" +
                "Authorization: Bearer jwt-keep-me\r\n" +
                "Authorization: NTLM ntlm-keep-me\r\n" +
                "Authorization: CustomScheme custom-keep-me\r\n",
        )

        assertEquals("HTTP/1.1 200 OK", reply.status)
        val received = server.received()
        assertFalse("Basic must be stripped", "bAsIc" in received || "dXNlcjpwYXNz" in received)
        assertFalse("Digest must be stripped", "DIGEST" in received)
        assertTrue("Bearer must stay", "Authorization: Bearer jwt-keep-me\r\n" in received)
        assertTrue("NTLM must stay", "Authorization: NTLM ntlm-keep-me\r\n" in received)
        assertTrue("Custom must stay", "Authorization: CustomScheme custom-keep-me\r\n" in received)
    }

    @Test
    fun `forward path matches Host header as well as absolute-form target`() {
        val server = track(ScriptedServer.replying("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok"))
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("Router.Home:8080")

        val reply = client.exchange(
            "GET ${server.url}/ HTTP/1.1\r\nHost: router.home:80\r\n${client.auth}" +
                "Authorization: Basic dXNlcjpwYXNz\r\n\r\n",
        )

        assertEquals("HTTP/1.1 200 OK", reply.status)
        val received = server.received()
        assertFalse("Host header match must strip Basic", "dXNlcjpwYXNz" in received)
    }

    @Test
    fun `forward path self-registers on 401 Basic or Digest, strips while unarmed, and passes through when armed`() {
        val mocks = track(SignInMocks(basePort = 0))
        val client = track(ProxyClient())
        val url = "http://127.0.0.1:${mocks.basicPlain.port}/"

        assertFalse(client.proxy.isAuthGated("127.0.0.1"))

        // First request: 401 Basic self-registers the host in hostsWithAuthCache.
        val first = client.forward("GET", url)
        assertEquals("HTTP/1.1 401 Unauthorized", first.status)
        assertTrue(client.proxy.isAuthGated("127.0.0.1"))
        assertEquals(0, mocks.basicPlain.attempts.get())

        // Unarmed cached credential is stripped; router never sees credentials and answers 401.
        val stripped = client.forward("GET", url, headers = "Authorization: ${basicHeader()}\r\n")
        assertEquals("HTTP/1.1 401 Unauthorized", stripped.status)
        assertEquals("stripped credential must not reach router", 0, mocks.basicPlain.attempts.get())

        // Armed: credential passes through unchanged -> 200 OK.
        client.proxy.armAuth("127.0.0.1:${mocks.basicPlain.port}")
        assertFalse(client.proxy.isAuthGated("127.0.0.1"))
        val allowed = client.forward("GET", url, headers = "Authorization: ${basicHeader()}\r\n")
        assertEquals("HTTP/1.1 200 OK", allowed.status)
        assertEquals(1, mocks.basicPlain.attempts.get())

        // Disarmed: gated again -> cached credential stripped again.
        client.proxy.disarmAuth("127.0.0.1")
        assertTrue(client.proxy.isAuthGated("127.0.0.1"))
        val blockedAgain = client.forward("GET", url, headers = "Authorization: ${basicHeader()}\r\n")
        assertEquals("HTTP/1.1 401 Unauthorized", blockedAgain.status)
        assertEquals(1, mocks.basicPlain.attempts.get())
    }

    @Test
    fun `forward path does NOT self-register on 401 with non-Basic non-Digest challenge`() {
        val server = track(
            ScriptedServer.replying("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Bearer realm=\"Basic\"\r\nContent-Length: 0\r\n\r\n"),
        )
        val client = track(ProxyClient())

        val reply = client.forward("GET", "${server.url}/")
        assertEquals("HTTP/1.1 401 Unauthorized", reply.status)
        assertFalse(client.proxy.isAuthGated("127.0.0.1"))
    }

    // --- 4. CONNECT/MITM path: fast path vs gated codec ---

    @Test
    fun `fast path is byte-identical raw pipe when not gated or when armed`() {
        val seenRequests = CopyOnWriteArrayList<String>()
        val server = track(
            ScriptedTlsServer { input, output, _ ->
                val head = HttpHead.read(input) ?: return@ScriptedTlsServer
                seenRequests += head.startLine + "\r\n" + head.headers.joinToString("") { "${it.name}: ${it.value}\r\n" }
                output.write(
                    ("HTTP/1.1 200 OK\r\nConnection: keep-alive\r\nKeep-Alive: timeout=10\r\n" +
                        "X-Raw:  untouched  \r\nContent-Length: 2\r\n\r\nok").toByteArray(Charsets.ISO_8859_1),
                )
                output.flush()
            },
        )
        val client = track(ProxyClient())

        fun verifyRawPipe() {
            client.tls("127.0.0.1", server.port).use { tls ->
                val rawReq = "GET /raw HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: keep-alive\r\n" +
                    "Keep-Alive: timeout=5\r\nAuthorization: Basic dXNlcjpwYXNz\r\n\r\n"
                tls.send(rawReq)
                val reply = readReply(tls)
                assertEquals("keep-alive", reply.head.first("Connection"))
                assertEquals("timeout=10", reply.head.first("Keep-Alive"))
                assertEquals("ok", reply.body)
            }
            val got = seenRequests.last()
            assertTrue("Connection: keep-alive must pass unchanged", "Connection: keep-alive\r\n" in got)
            assertTrue("Keep-Alive must pass unchanged", "Keep-Alive: timeout=5\r\n" in got)
            assertTrue("Basic auth must pass unchanged", "Authorization: Basic dXNlcjpwYXNz\r\n" in got)
        }

        // Never challenged -> fast path
        verifyRawPipe()

        // Challenged AND armed -> fast path
        client.proxy.noteAuthChallenge("127.0.0.1")
        client.proxy.armAuth("127.0.0.1")
        verifyRawPipe()
    }

    @Test
    fun `gated HTTPS strips Basic and Digest, keeps Bearer and injects Connection close on request and final non-1xx response`() {
        val seenHeads = CopyOnWriteArrayList<HttpHead>()
        val server = track(
            ScriptedTlsServer { input, output, _ ->
                val head = HttpHead.read(input) ?: return@ScriptedTlsServer
                seenHeads += head
                // Send interim 100 Continue (must NOT get Connection: close), then 200 OK with Keep-Alive.
                output.write(
                    ("HTTP/1.1 100 Continue\r\n\r\n" +
                        "HTTP/1.1 200 OK\r\nConnection: keep-alive\r\nKeep-Alive: timeout=5\r\n" +
                        "Content-Length: 2\r\n\r\nok").toByteArray(Charsets.ISO_8859_1),
                )
                output.flush()
            },
        )
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1")

        client.tls("127.0.0.1", server.port).use { tls ->
            tls.send(
                "GET /check HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
                    "Connection: keep-alive\r\nKeep-Alive: timeout=30\r\n" +
                    "Authorization: Basic dXNlcjpwYXNz\r\n" +
                    "Authorization: Digest username=\"a\", realm=\"r\"\r\n" +
                    "Authorization: Bearer keep-token\r\n\r\n",
            )
            val input = BufferedInputStream(tls.getInputStream())
            val interim = HttpHead.read(input)!!
            assertEquals("HTTP/1.1 100 Continue", interim.startLine)
            assertNull("1xx must not get Connection: close", interim.first("Connection"))

            val (finalHead, body) = readOneResponse(input)
            assertEquals("HTTP/1.1 200 OK", finalHead.startLine)
            assertEquals("close", finalHead.first("Connection"))
            assertNull("Keep-Alive must be stripped from response", finalHead.first("Keep-Alive"))
            assertEquals("ok", body)
        }

        val req = seenHeads.single()
        assertEquals(listOf("Bearer keep-token"), req.all("Authorization"))
        assertEquals("close", req.first("Connection"))
        assertNull("Keep-Alive must be stripped from request", req.first("Keep-Alive"))
    }

    @Test
    fun `per-request inspection on keep-alive strips cached Basic on request #2`() {
        val mocks = track(SignInMocks(basePort = 0))
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1:${mocks.basicKeepAlive.port}")

        // basicKeepAlive ignores Connection: close and keeps its TLS socket open after GET /.
        client.tls("127.0.0.1", mocks.basicKeepAlive.port).use { tls ->
            val input = BufferedInputStream(tls.getInputStream())

            // Request #1: unauthenticated GET / -> 200 OK (with Connection: close injected by proxy).
            tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: keep-alive\r\n\r\n")
            val (head1, body1) = readOneResponse(input)
            assertEquals("HTTP/1.1 200 OK", head1.startLine)
            assertEquals("close", head1.first("Connection"))
            assertTrue("/admin" in body1)

            // Request #2 on the SAME keep-alive connection carrying cached Basic -> MUST be stripped -> 401!
            tls.send("GET /admin HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: ${basicHeader()}\r\n\r\n")
            val (head2, _) = readOneResponse(input)
            assertEquals("HTTP/1.1 401 Unauthorized", head2.startLine)
            assertEquals("close", head2.first("Connection"))
            assertEquals("request #2 Basic credential must never reach router", 0, mocks.basicKeepAlive.attempts.get())
        }
    }

    @Test
    fun `pipelined requests on gated HTTPS strip Basic on request #2`() {
        val mocks = track(SignInMocks(basePort = 0))
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1")

        client.tls("127.0.0.1", mocks.basicKeepAlive.port).use { tls ->
            val input = BufferedInputStream(tls.getInputStream())
            // Send both requests back-to-back before reading response #1.
            tls.send(
                "GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n" +
                    "GET /admin HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: ${basicHeader()}\r\nConnection: close\r\n\r\n",
            )
            val (head1, _) = readOneResponse(input)
            val (head2, _) = readOneResponse(input)
            assertEquals("HTTP/1.1 200 OK", head1.startLine)
            assertEquals("HTTP/1.1 401 Unauthorized", head2.startLine)
            assertEquals(0, mocks.basicKeepAlive.attempts.get())
        }
    }

    @Test
    fun `if host becomes armed mid-connection, current gated connection still closes after its response`() {
        val requestArrived = CountDownLatch(1)
        val allowReply = CountDownLatch(1)
        val requestsSeen = CopyOnWriteArrayList<HttpHead>()
        val server = track(
            ScriptedTlsServer { input, output, _ ->
                // Keep-alive server: ignores Connection: close and waits for another request.
                while (true) {
                    val head = HttpHead.read(input) ?: break
                    requestsSeen += head
                    requestArrived.countDown()
                    allowReply.await(5, TimeUnit.SECONDS)
                    output.write(
                        "HTTP/1.1 200 OK\r\nConnection: Keep-Alive\r\nContent-Length: 2\r\n\r\nok".toByteArray(),
                    )
                    output.flush()
                }
            },
        )
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1")

        client.tls("127.0.0.1", server.port).use { tls ->
            tls.send("GET /first HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: ${basicHeader()}\r\n\r\n")
            assertTrue(requestArrived.await(5, TimeUnit.SECONDS))

            // Arm the host while request #1 is in flight!
            client.proxy.armAuth("127.0.0.1")
            allowReply.countDown()

            val input = BufferedInputStream(tls.getInputStream())
            val (head1, body1) = readOneResponse(input)
            assertEquals("HTTP/1.1 200 OK", head1.startLine)
            assertEquals("close", head1.first("Connection"))
            assertEquals("ok", body1)

            // Current connection MUST close immediately after response #1 (clean EOF).
            tls.soTimeout = 3_000
            assertEquals("expected clean EOF after response", -1, input.read())
        }
        assertEquals(1, requestsSeen.size)
        assertNull("request #1 was sent while gated so Basic was stripped", requestsSeen.single().first("Authorization"))
    }

    // --- 5. Upgrade / 101 handling ---

    @Test
    fun `Upgrade request on gated HTTPS omits Connection close, strips Basic, and hands off 101 to raw pipe`() {
        val router = track(MockRouter())
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1")

        client.tls("127.0.0.1", router.ports.tls).use { tls ->
            tls.send(
                "GET /ws HTTP/1.1\r\nHost: 127.0.0.1\r\nUpgrade: websocket\r\n" +
                    "Connection: keep-alive, Upgrade\r\nKeep-Alive: timeout=5\r\n" +
                    "Authorization: ${basicHeader()}\r\nAuthorization: Bearer ws-token\r\n" +
                    "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n",
            )
            val input = BufferedInputStream(tls.getInputStream())
            val head = HttpHead.read(input)!!
            assertEquals("HTTP/1.1 101 Switching Protocols", head.startLine)
            assertEquals("Upgrade", head.first("Connection"))
            assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", head.first("Sec-WebSocket-Accept"))

            // Raw pipe active both ways: echo two WebSocket text frames.
            for (msg in listOf("ping", "pong")) {
                val mask = byteArrayOf(1, 2, 3, 4)
                val payload = msg.toByteArray()
                val masked = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
                tls.getOutputStream().write(byteArrayOf(0x81.toByte(), (0x80 or payload.size).toByte()) + mask + masked)
                tls.getOutputStream().flush()

                val data = DataInputStream(input)
                assertEquals(0x81, data.read())
                val len = data.read()
                val reply = String(ByteArray(len).also(data::readFully))
                assertEquals("echo:$msg", reply)
            }
        }

        val seen = router.requests.single().headers
        assertEquals(listOf("Bearer ws-token"), seen.all("Authorization"))
        assertEquals("Upgrade", seen.first("Connection"))
        assertNull(seen.first("Keep-Alive"))
    }

    @Test
    fun `Upgrade request declined with 401 gets Connection close and relays body`() {
        val server = track(
            ScriptedTlsServer { input, output, _ ->
                HttpHead.read(input) ?: return@ScriptedTlsServer
                output.write(
                    ("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"WS\"\r\n" +
                        "Connection: Keep-Alive\r\nContent-Length: 4\r\n\r\nnope").toByteArray(),
                )
                output.flush()
            },
        )
        val client = track(ProxyClient())
        client.proxy.noteAuthChallenge("127.0.0.1")

        client.tls("127.0.0.1", server.port).use { tls ->
            tls.send(
                "GET /ws HTTP/1.1\r\nHost: 127.0.0.1\r\nUpgrade: websocket\r\n" +
                    "Connection: Upgrade\r\nAuthorization: ${basicHeader()}\r\n\r\n",
            )
            val reply = readReply(tls)
            assertEquals("HTTP/1.1 401 Unauthorized", reply.status)
            assertEquals("close", reply.head.first("Connection"))
            assertEquals("nope", reply.body)
        }
    }

    // --- 6. closeTunnels across idle + active sockets and multiple ports ---

    @Test
    fun `closeTunnels closes idle and active sockets across every port and leaves other hosts open`() {
        val mocks = track(SignInMocks(basePort = 0))
        val activeStarted = CountDownLatch(1)
        val activeUpstreamClosed = CountDownLatch(1)
        val activeServer = track(
            ScriptedTlsServer { input, output, _ ->
                HttpHead.read(input) ?: return@ScriptedTlsServer
                output.write("HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n\r\npartial".toByteArray())
                output.flush()
                activeStarted.countDown()
                // Hold open until coupled close tears down the upstream side too.
                try {
                    while (input.read() >= 0) {
                        // wait for EOF
                    }
                } finally {
                    activeUpstreamClosed.countDown()
                }
            },
        )
        val rawUpstreamClosed = CountDownLatch(1)
        val rawServer = track(
            ScriptedServer { input, _ ->
                try {
                    while (input.read() >= 0) {
                        // wait for EOF
                    }
                } finally {
                    rawUpstreamClosed.countDown()
                }
            },
        )
        val forwardStarted = CountDownLatch(1)
        val forwardUpstreamClosed = CountDownLatch(1)
        val slowForwardServer = track(
            ScriptedServer { input, output ->
                head(input)
                output.write("HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n\r\npartial".toByteArray())
                output.flush()
                forwardStarted.countDown()
                try {
                    while (input.read() >= 0) {
                        // wait for EOF
                    }
                } finally {
                    forwardUpstreamClosed.countDown()
                }
            },
        )

        val resolver = HostResolver { listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) }
        val client = track(ProxyClient(scope = Scope(resolver = resolver, allowLoopback = true)))

        // 1. Idle TLS tunnel on port A (basicKeepAlive)
        val idleTls = track(client.tls("127.0.0.1", mocks.basicKeepAlive.port))
        idleTls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        val idleIn = BufferedInputStream(idleTls.getInputStream())
        assertEquals("HTTP/1.1 200 OK", readOneResponse(idleIn).first.startLine)

        // 2. Active in-flight TLS tunnel on port B (activeServer, non-standard port)
        val activeTls = track(client.tls("127.0.0.1", activeServer.port))
        activeTls.send("GET /stream HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        assertTrue(activeStarted.await(5, TimeUnit.SECONDS))

        // 3. Raw CONNECT tunnel on port C (rawServer)
        val rawTunnel = track(client.tunnel("127.0.0.1:${rawServer.port}"))
        rawTunnel.send("GET /ws HTTP/1.1\r\n\r\n")

        // 4. Active plain-HTTP forward connection on port D (slowForwardServer)
        val forwardSocket = track(client.open())
        forwardSocket.send("GET ${slowForwardServer.url}/slow HTTP/1.1\r\nHost: 127.0.0.1\r\n${client.auth}\r\n")
        assertTrue(forwardStarted.await(5, TimeUnit.SECONDS))

        // 5. Separate host resolving to the same loopback IP: must stay open!
        val otherHostTls = track(client.tls("other.router", mocks.basicKeepAlive.port))
        otherHostTls.send("GET / HTTP/1.1\r\nHost: other.router\r\n\r\n")
        val otherIn = BufferedInputStream(otherHostTls.getInputStream())
        assertEquals("HTTP/1.1 200 OK", readOneResponse(otherIn).first.startLine)

        // Close all tunnels for 127.0.0.1 (using a :port suffix to prove canonical matching).
        client.proxy.closeTunnels("127.0.0.1:${mocks.basicAltPort.port}")

        assertTrue("idle TLS client socket must close", closedWithin(idleTls, 3_000))
        assertTrue("active TLS client socket must close", closedWithin(activeTls, 3_000))
        assertTrue("active TLS upstream socket must close (coupled)", activeUpstreamClosed.await(3, TimeUnit.SECONDS))
        assertTrue("raw tunnel client socket must close", closedWithin(rawTunnel, 3_000))
        assertTrue("raw tunnel upstream socket must close (coupled)", rawUpstreamClosed.await(3, TimeUnit.SECONDS))
        assertTrue("active forward client socket must close", closedWithin(forwardSocket, 3_000))
        assertTrue("active forward upstream socket must close (coupled)", forwardUpstreamClosed.await(3, TimeUnit.SECONDS))

        // Other host's tunnel still works!
        otherHostTls.send("GET / HTTP/1.1\r\nHost: other.router\r\n\r\n")
        assertEquals("HTTP/1.1 200 OK", readOneResponse(otherIn).first.startLine)
    }

    // --- 7. Full end-to-end Digest + Basic + non-standard-port cycle & log hygiene ---

    @Test
    fun `full HTTPS Digest and non-standard-port gate lifecycle and coarse-only logging`() {
        val logs = CopyOnWriteArrayList<String>()
        val mocks = track(SignInMocks(basePort = 0))
        val client = track(ProxyClient(log = { logs += it }))

        // 1. Initial challenge on Digest HTTPS mock -> app notes challenge.
        val challengeReply = client.tls("127.0.0.1", mocks.digest.port).use { tls ->
            tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
            readReply(tls)
        }
        assertEquals("HTTP/1.1 401 Unauthorized", challengeReply.status)
        val wwwAuth = challengeReply.head.first("WWW-Authenticate")!!
        val digestCred = SignInMock.digestAuthorization("GET", "/", wwwAuth)
        client.proxy.noteAuthChallenge("127.0.0.1:${mocks.digest.port}")
        assertTrue(client.proxy.isAuthGated("127.0.0.1:${mocks.basicAltPort.port}"))

        // 2. Unarmed: Digest credential on port digest AND Basic credential on alt port are BOTH stripped.
        val strippedDigest = client.tls("127.0.0.1", mocks.digest.port).use { tls ->
            tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: $digestCred\r\nConnection: close\r\n\r\n")
            readReply(tls)
        }
        assertEquals("HTTP/1.1 401 Unauthorized", strippedDigest.status)
        assertEquals(0, mocks.digest.attempts.get())

        val strippedAlt = client.tls("127.0.0.1", mocks.basicAltPort.port).use { tls ->
            tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: ${basicHeader()}\r\nConnection: close\r\n\r\n")
            readReply(tls)
        }
        assertEquals("HTTP/1.1 401 Unauthorized", strippedAlt.status)
        assertEquals(0, mocks.basicAltPort.attempts.get())

        // 3. Armed: Digest and Basic both succeed!
        client.proxy.armAuth("127.0.0.1")
        val okDigest = client.tls("127.0.0.1", mocks.digest.port).use { tls ->
            tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: $digestCred\r\nConnection: close\r\n\r\n")
            readReply(tls)
        }
        assertEquals("HTTP/1.1 200 OK", okDigest.status)
        assertTrue("Digest home" in okDigest.body)
        assertEquals(1, mocks.digest.attempts.get())

        // 4. Verify logs emit only coarse events and NEVER credentials or header values.
        assertNotNull("expected auth.gate.on log", logs.firstOrNull { "auth.gate.on" in it })
        assertNotNull("expected auth.strip log", logs.firstOrNull { "auth.strip" in it })
        val allLogs = logs.joinToString("\n")
        val secretBasic = Base64.getEncoder().encodeToString("${MockSignIn.USER}:${MockSignIn.PASSWORD}".toByteArray())
        assertFalse("password must never appear in logs", MockSignIn.PASSWORD in allLogs)
        assertFalse("Basic token must never appear in logs", secretBasic in allLogs)
        assertFalse("Digest header must never appear in logs", digestCred in allLogs)
        assertFalse("WWW-Authenticate header must never appear in logs", wwwAuth in allLogs)
        assertFalse("Digest nonce must never appear in logs", "rp-nonce-" in allLogs)
    }
}
