package io.github.engmohamedhosny.routerpage.mock

import io.github.engmohamedhosny.routerpage.proxy.Header
import io.github.engmohamedhosny.routerpage.proxy.HttpHead
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.TlsServerProtocol
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class MockPorts(val http: Int = 0, val https: Int = 0, val tls: Int = 0, val tripleDes: Int = 0)

data class MockRequest(
    val scheme: String,
    val method: String,
    val path: String,
    val headers: HttpHead,
    val body: String = "",
)

/**
 * Mock legacy routers for the JVM tests and the emulator gates (plan §13):
 *
 *   http       plain HTTP; `/` answers 307 to https, like the HG531
 *   https      the TLS 1.3 blackhole: silent when [silent] says so, otherwise forwards to `tls`
 *   tls        TLS 1.0 only, AES256-SHA, expired self-signed certificate, no RFC 5746
 *   tripleDes  the same, but DES-CBC3-SHA only
 */
class MockRouter(
    requested: MockPorts = MockPorts(),
    private val silent: (ClientHelloInfo) -> Boolean = { it.offersTls13 },
    private val log: (String) -> Unit = {},
) : Closeable {

    val cert = MockCert.expired()
    private val crypto = LegacyRouterTlsServer.crypto()
    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val workers = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val sockets: MutableSet<Socket> = Collections.synchronizedSet(HashSet())

    val requests = CopyOnWriteArrayList<MockRequest>()
    val blackholed = AtomicInteger()

    private val httpServer = ServerSocket(requested.http, 50, loopback)
    private val httpsServer = ServerSocket(requested.https, 50, loopback)
    private val tlsServer = ServerSocket(requested.tls, 50, loopback)
    private val tripleDesServer = ServerSocket(requested.tripleDes, 50, loopback)

    val ports = MockPorts(httpServer.localPort, httpsServer.localPort, tlsServer.localPort, tripleDesServer.localPort)

    init {
        accept(httpServer) { socket -> serveHttp("http", socket.getInputStream(), socket.getOutputStream()) }
        accept(tlsServer) { serveTls(it, CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA) }
        accept(tripleDesServer) { serveTls(it, CipherSuite.TLS_RSA_WITH_3DES_EDE_CBC_SHA) }
        accept(httpsServer, ::front)
    }

    private fun accept(server: ServerSocket, handle: (Socket) -> Unit) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                sockets += socket
                workers.execute {
                    var keepOpen = false
                    try {
                        handle(socket)
                    } catch (e: KeepSilent) {
                        keepOpen = true // the blackhole: no alert, no close
                    } catch (e: Exception) {
                        log("mock connection ended: ${e.javaClass.simpleName}: ${e.message}")
                    }
                    if (!keepOpen) {
                        socket.closeQuietly()
                        sockets -= socket
                    }
                }
            }
        }
    }

    private class KeepSilent : RuntimeException()

    private fun front(client: Socket) {
        val input = DataInputStream(client.getInputStream())
        val header = ByteArray(5).also(input::readFully)
        val body = ByteArray(((header[3].toInt() and 0xff) shl 8) or (header[4].toInt() and 0xff)).also(input::readFully)
        val record = header + body
        val hello = ClientHelloInfo.parse(record)
        if (hello != null && silent(hello)) {
            blackholed.incrementAndGet()
            log("mock front: silent for ClientHello offering ${hello.supportedVersions}")
            throw KeepSilent()
        }
        val upstream = Socket(loopback, ports.tls)
        sockets += upstream
        try {
            upstream.getOutputStream().write(record)
            val back = thread(isDaemon = true) {
                pump(upstream.getInputStream(), client.getOutputStream())
                client.closeQuietly()
            }
            pump(input, upstream.getOutputStream())
            upstream.closeQuietly()
            back.join()
        } finally {
            upstream.closeQuietly()
            sockets -= upstream
        }
    }

    private fun pump(from: InputStream, to: OutputStream) {
        try {
            from.copyTo(to, 16 * 1024)
        } catch (_: IOException) {
            // either side went away
        }
    }

    private fun serveTls(socket: Socket, cipherSuite: Int) {
        val protocol = TlsServerProtocol(socket.getInputStream(), socket.getOutputStream())
        protocol.accept(LegacyRouterTlsServer(crypto, cert, cipherSuite))
        serveHttp("https", protocol.inputStream, protocol.outputStream)
        protocol.close()
    }

    private fun serveHttp(scheme: String, rawInput: InputStream, output: OutputStream) {
        val input = BufferedInputStream(rawInput)
        while (true) {
            val head = HttpHead.read(input) ?: return
            val parts = head.startLine.split(' ')
            if (parts.size < 3) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')
            log("mock $scheme $method $path")
            if (path == "/ws" && head.first("Upgrade").equals("websocket", ignoreCase = true)) {
                requests += MockRequest(scheme, method, path, head)
                webSocket(head, input, output)
                return
            }
            val body = StringBuilder()
            head.first("Content-Length")?.toIntOrNull()?.let { length ->
                repeat(length) { body.append(input.read().toChar()) }
            }
            val request = MockRequest(scheme, method, path, head, body.toString())
            requests += request
            if (quirk(request, output)) return
            respond(scheme, path, head, output)
            if (head.first("Connection").equals("close", ignoreCase = true)) return
        }
    }

    /**
     * The framing and auth cases of plan §13, written byte for byte. Each ends its connection.
     * Returns false for any other path.
     */
    private fun quirk(request: MockRequest, output: OutputStream): Boolean {
        val authorization = request.headers.first("Authorization")
        fun ok(body: String, extra: String = "") =
            "HTTP/1.1 200 OK\r\n${extra}Content-Length: ${body.length}\r\n\r\n" +
                if (request.method == "HEAD") "" else body

        fun attachment(body: String) = ok(
            body,
            "Content-Type: application/octet-stream\r\nContent-Disposition: attachment; filename=\"config.bin\"\r\n",
        )

        fun challenge(vararg values: String) = "HTTP/1.1 401 Unauthorized\r\n" +
            values.joinToString("") { "WWW-Authenticate: $it\r\n" } + "Content-Length: 3\r\n\r\n401"

        val reply = when (request.path) {
            "/chunked" -> "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n$CHUNKED_BODY"
            "/eof" -> "HTTP/1.0 200 OK\r\nContent-Type: text/html\r\n\r\n<p>until close</p>"
            "/head" -> ok("twelve bytes")
            "/no-content" -> "HTTP/1.1 204 No Content\r\n\r\n"
            "/not-modified" -> "HTTP/1.1 304 Not Modified\r\nETag: \"v1\"\r\n\r\n"
            "/malformed" -> "HTTP/1.0  200\nServer : mini\nnot a header\nX-Folded: one\n two\nContent-Length: 2\n\nok"
            "/bad-length" -> "HTTP/1.1 200 OK\r\nContent-Length: abc\r\n\r\nok"
            "/login-basic" -> if (authorization?.startsWith("Basic ") == true) {
                ok(authorization)
            } else {
                challenge("Basic realm=\"Mock Router\"")
            }
            "/login-digest" -> if (authorization?.startsWith("Digest ") == true) {
                ok(authorization)
            } else {
                challenge(DIGEST_CHALLENGE)
            }
            "/download" -> attachment(ATTACHMENT)
            "/export" -> if (request.method == "POST") attachment("exported:${request.body}") else return false
            else -> return false
        }
        output.write(reply.toByteArray(Charsets.ISO_8859_1))
        output.flush()
        return true
    }

    private fun respond(scheme: String, path: String, head: HttpHead, output: OutputStream) {
        val host = (head.first("Host") ?: "127.0.0.1").substringBeforeLast(':')
        val secure = scheme == "https"
        val otherOrigin = "https://$host:${ports.tripleDes}"
        fun send(status: String, type: String, body: String, extra: List<Header> = emptyList()) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            HttpHead.write(
                output, "HTTP/1.1 $status",
                extra + Header("Content-Type", type) + Header("Content-Length", bytes.size.toString()) +
                    Header("Cache-Control", "no-store"),
            )
            output.write(bytes)
            output.flush()
        }
        val html = "text/html; charset=utf-8"
        when (path) {
            "/" -> if (secure) {
                send("200 OK", html, MockPages.main(true, otherOrigin))
            } else {
                send("307 Temporary Redirect", html, "", listOf(Header("Location", "https://$host:${ports.https}/")))
            }
            "/plain" -> send("200 OK", html, MockPages.main(secure, otherOrigin))
            "/frames" -> send("200 OK", html, MockPages.frameset(secure, otherOrigin))
            "/frame-a" -> send("200 OK", html, MockPages.frame("frame-a"))
            "/frame-b" -> send("200 OK", html, MockPages.frame("frame-b"))
            "/xhr" -> send("200 OK", "text/plain", "xhr-ok")
            "/style.css" -> send("200 OK", "text/css", MockPages.STYLE)
            "/sub.js" -> send("200 OK", "application/javascript", MockPages.SUB_SCRIPT)
            "/other.js" -> send("200 OK", "application/javascript", MockPages.OTHER_SCRIPT)
            "/basic" -> send(
                "401 Unauthorized", html, "<title>401 from the router</title>router says 401",
                listOf(Header("WWW-Authenticate", "Basic realm=\"Mock Router\"")),
            )
            else -> send("404 Not Found", "text/plain", "not found")
        }
    }

    /** Enough of RFC 6455 to echo one short text message at a time. */
    @OptIn(ExperimentalEncodingApi::class)
    private fun webSocket(head: HttpHead, input: InputStream, output: OutputStream) {
        val key = head.first("Sec-WebSocket-Key") ?: return
        val accept = Base64.Default.encode(
            MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.ISO_8859_1)),
        )
        HttpHead.write(
            output, "HTTP/1.1 101 Switching Protocols",
            listOf(Header("Upgrade", "websocket"), Header("Connection", "Upgrade"), Header("Sec-WebSocket-Accept", accept)),
        )
        output.flush()
        val data = DataInputStream(input)
        while (true) {
            val first = data.read()
            if (first < 0) return
            val second = data.read()
            val length = second and 0x7f
            if (length > 125) return
            val mask = ByteArray(4).also(data::readFully)
            val payload = ByteArray(length).also(data::readFully)
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            if (first and 0x0f == 0x8) { // close
                output.write(byteArrayOf(0x88.toByte(), 0))
                output.flush()
                return
            }
            val reply = "echo:".toByteArray() + payload
            output.write(byteArrayOf(0x81.toByte(), reply.size.toByte()) + reply)
            output.flush()
        }
    }

    companion object {
        const val CHUNKED_BODY = "5;q=1\r\nhello\r\n6\r\n world\r\n0\r\nX-Checksum: abc\r\n\r\n"
        const val DIGEST_CHALLENGE = "Digest realm=\"Mock Router\", qop=\"auth\", nonce=\"n-1\", opaque=\"o-1\""

        /** Every byte value once, as a Latin-1 string. */
        val ATTACHMENT = String(CharArray(256) { it.toChar() })
    }

    override fun close() {
        listOf(httpServer, httpsServer, tlsServer, tripleDesServer).forEach {
            try {
                it.close()
            } catch (_: IOException) {
                // already closed
            }
        }
        synchronized(sockets) { sockets.toList() }.forEach { it.closeQuietly() }
        workers.shutdownNow()
    }
}
