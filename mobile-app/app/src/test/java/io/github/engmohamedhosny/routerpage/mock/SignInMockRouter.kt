package io.github.engmohamedhosny.routerpage.mock

import io.github.engmohamedhosny.routerpage.proxy.Header
import io.github.engmohamedhosny.routerpage.proxy.HttpHead
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.TlsServerProtocol
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The sign-in each mock accepts. The instrumented tests use the same pair. */
object MockSignIn {
    const val USER = "admin"
    const val PASSWORD = "Zq7mockPw-4821xk"
}

enum class MockKind {
    /** HG531-like form: plain http answers 307 to https on the same port (TLS 1.0). */
    HG531,

    /** ZyXEL-like single-page app: the app itself moves http to https. */
    ZYXEL,

    /** HG531-like form on plain http only. */
    PLAIN_FORM,

    /** HTTP Basic: plain http answers 307 to https on the same port. */
    BASIC,

    /** HTTP Basic on plain http only. */
    BASIC_PLAIN,
}

/**
 * One mock router on one port, speaking TLS 1.0 (no RFC 5746) or plain HTTP, told apart by the
 * first byte, so that an http → https redirect keeps the host and port like on a real router.
 * [attempts] counts every credential that reached it.
 */
class SignInMock(
    val name: String,
    private val kind: MockKind,
    requestedPort: Int,
    private val log: (String) -> Unit = {},
) : Closeable {
    private val crypto = LegacyRouterTlsServer.crypto()

    @Volatile
    private var cert = MockCert.expired()

    val attempts = AtomicInteger()

    /** Credentials that arrived without encryption. */
    val plainAttempts = AtomicInteger()

    private val server = ServerSocket(requestedPort, 50, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val workers = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val sockets: MutableSet<Socket> = Collections.synchronizedSet(HashSet())
    private val realm = "Mock $name ${System.nanoTime()}"

    val port: Int get() = server.localPort

    private val tls = kind == MockKind.HG531 || kind == MockKind.ZYXEL || kind == MockKind.BASIC

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                sockets += socket
                workers.execute {
                    try {
                        serve(socket)
                    } catch (e: Exception) {
                        log("$name: connection ended: ${e.javaClass.simpleName}")
                    } finally {
                        socket.closeQuietly()
                        sockets -= socket
                    }
                }
            }
        }
    }

    /** A new certificate, as after a reset: open connections are dropped. */
    fun rotateCertificate() {
        cert = MockCert.expired()
        drop()
    }

    private fun drop() = synchronized(sockets) { sockets.toList() }.forEach { it.closeQuietly() }

    private fun serve(socket: Socket) {
        val input = PushbackInputStream(socket.getInputStream(), 1)
        val first = input.read()
        if (first < 0) return
        input.unread(first)
        if (first == TLS_HANDSHAKE) {
            if (!tls) return
            val protocol = TlsServerProtocol(input, socket.getOutputStream())
            protocol.accept(LegacyRouterTlsServer(crypto, cert, CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA))
            serveHttp(true, socket, protocol.inputStream, protocol.outputStream)
            protocol.close()
        } else {
            serveHttp(false, socket, input, socket.getOutputStream())
        }
    }

    // Lets the client close first: on the emulator's NAT a server that writes and closes at once
    // sometimes loses the last byte (m0-findings.md).
    private fun serveHttp(secure: Boolean, socket: Socket, rawInput: InputStream, output: OutputStream) {
        val input = BufferedInputStream(rawInput)
        while (true) {
            val head = try {
                HttpHead.read(input)
            } catch (_: InterruptedIOException) {
                null // the linger ran out
            } ?: return
            val parts = head.startLine.split(' ')
            if (parts.size < 3) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')
            val body = StringBuilder()
            head.first("Content-Length")?.toIntOrNull()?.let { length -> repeat(length) { body.append(input.read().toChar()) } }
            log("$name ${if (secure) "https" else "http"} $method $path")
            respond(secure, method, path, head, body.toString(), output)
            if (head.first("Connection").equals("close", ignoreCase = true)) socket.soTimeout = LINGER_MILLIS
        }
    }

    private fun respond(secure: Boolean, method: String, path: String, head: HttpHead, body: String, output: OutputStream) {
        fun send(status: String, type: String, text: String, extra: List<Header> = emptyList()) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            HttpHead.write(
                output, "HTTP/1.1 $status",
                extra + Header("Content-Type", type) + Header("Content-Length", bytes.size.toString()) +
                    Header("Cache-Control", "no-store"),
            )
            output.write(bytes)
            output.flush()
        }
        fun html(text: String, status: String = "200 OK", extra: List<Header> = emptyList()) =
            send(status, "text/html; charset=utf-8", text, extra)
        fun notFound() = send("404 Not Found", "text/plain", "not found")
        fun received() {
            attempts.incrementAndGet()
            if (!secure) plainAttempts.incrementAndGet()
        }

        // like the HG531 and a Basic router that insist on https
        if (!secure && (kind == MockKind.HG531 || kind == MockKind.BASIC)) {
            val host = head.first("Host") ?: "127.0.0.1:$port"
            return send("307 Temporary Redirect", "text/plain", "", listOf(Header("Location", "https://$host$path")))
        }

        when (kind) {
            MockKind.HG531, MockKind.PLAIN_FORM -> when {
                method == "POST" && path == "/index/login.cgi" -> {
                    received()
                    if (formMatches(body)) {
                        html("", "302 Found", listOf(Header("Location", "/index.asp"), Header("Set-Cookie", "session=mock; Path=/")))
                    } else {
                        html(SignInPages.hg531Login("The username or password is incorrect."))
                    }
                }
                path == "/" -> html(SignInPages.hg531Login())
                path == "/index.asp" -> html(SignInPages.HG531_HOME)
                else -> notFound()
            }

            MockKind.ZYXEL -> when {
                method == "POST" && path == "/UserLogin" -> {
                    received()
                    val user = jsonValue(body, "Input_Account")
                    val password = jsonValue(body, "Input_Passwd")?.let(::decode)
                    if (user == MockSignIn.USER && password == MockSignIn.PASSWORD) {
                        send("200 OK", "application/json", """{"result":"ZCFG_SUCCESS"}""")
                    } else {
                        send("401 Unauthorized", "application/json", """{"result":"Invalid Username or Password"}""")
                    }
                }
                path == "/static/js/zyxel.js" -> send("200 OK", "application/javascript", SignInPages.zyxelScript)
                path == "/" || path == "/login" || path == "/home" -> html(SignInPages.zyxelIndex)
                else -> notFound()
            }

            MockKind.BASIC, MockKind.BASIC_PLAIN -> {
                if (path != "/") return notFound()
                val authorization = head.first("Authorization")
                if (authorization != null) received()
                val expected = "Basic " + Base64.getEncoder()
                    .encodeToString("${MockSignIn.USER}:${MockSignIn.PASSWORD}".toByteArray())
                if (authorization == expected) {
                    html(SignInPages.BASIC_HOME)
                } else {
                    html(
                        "<title>401</title>router says 401", "401 Unauthorized",
                        listOf(Header("WWW-Authenticate", "Basic realm=\"$realm\"")),
                    )
                }
            }
        }
    }

    private fun formMatches(body: String): Boolean {
        val fields = body.split('&').associate {
            val (key, value) = it.split('=', limit = 2).let { pair -> pair[0] to pair.getOrElse(1) { "" } }
            key to java.net.URLDecoder.decode(value, "UTF-8")
        }
        return fields["Username"] == MockSignIn.USER && fields["Password"]?.let(::decode) == MockSignIn.PASSWORD
    }

    private fun decode(base64: String): String? = try {
        String(Base64.getDecoder().decode(base64), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun jsonValue(body: String, key: String): String? =
        Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)

    override fun close() {
        try {
            server.close()
        } catch (_: IOException) {
            // already closed
        }
        drop()
        workers.shutdownNow()
    }

    private companion object {
        const val TLS_HANDSHAKE = 0x16
        const val LINGER_MILLIS = 2_000
    }
}

/**
 * The set of sign-in mocks plus a plain-http control port the instrumented tests talk to directly
 * (not through the app's proxy):
 *
 *   GET /stats            `name=attempts/plainAttempts` per line
 *   GET /rotate?<name>    a new certificate for that mock
 */
class SignInMocks(private val basePort: Int = BASE_PORT, private val log: (String) -> Unit = {}) : Closeable {
    private fun port(offset: Int) = if (basePort == 0) 0 else basePort + offset

    val hg531 = SignInMock("hg531", MockKind.HG531, port(0), log)
    val zyxel = SignInMock("zyxel", MockKind.ZYXEL, port(1), log)
    val plain = SignInMock("plain", MockKind.PLAIN_FORM, port(2), log)
    // two of each Basic router: Chromium caches a good credential per origin for the whole process
    val basic = SignInMock("basic", MockKind.BASIC, port(3), log)
    val basicBad = SignInMock("basicbad", MockKind.BASIC, port(4), log)
    val basicPlain = SignInMock("basicplain", MockKind.BASIC_PLAIN, port(5), log)

    private val all = listOf(hg531, zyxel, plain, basic, basicBad, basicPlain)

    private val control = ServerSocket(port(9), 50, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    val controlPort: Int get() = control.localPort

    init {
        thread(isDaemon = true) {
            while (!control.isClosed) {
                try {
                    control.accept().use(::answer)
                } catch (e: IOException) {
                    if (control.isClosed) break
                    log("control: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    private fun answer(socket: Socket) {
        socket.soTimeout = 5_000
        val head = HttpHead.read(socket.getInputStream()) ?: return
        val target = head.startLine.split(' ').getOrNull(1) ?: return
        val text = when {
            target == "/stats" -> all.joinToString("\n") { "${it.name}=${it.attempts.get()}/${it.plainAttempts.get()}" }
            target.startsWith("/rotate?") -> {
                val name = target.substringAfter('?')
                all.first { it.name == name }.rotateCertificate()
                "rotated $name"
            }
            else -> "unknown"
        }
        val bytes = text.toByteArray()
        val output = socket.getOutputStream()
        HttpHead.write(
            output, "HTTP/1.1 200 OK",
            listOf(Header("Content-Type", "text/plain"), Header("Content-Length", bytes.size.toString()), Header("Connection", "close")),
        )
        output.write(bytes)
        output.flush()
        // as above: let the caller close first
        try {
            while (socket.getInputStream().read() >= 0) {
                // drain until client closes
            }
        } catch (_: IOException) {
            // the read timeout
        }
    }

    override fun close() {
        try {
            control.close()
        } catch (_: IOException) {
            // already closed
        }
        all.forEach { it.close() }
    }

    companion object {
        /** hg531 18600, zyxel 18601, plain 18602, basic 18603, basicbad 18604, basicplain 18605, control 18609 */
        const val BASE_PORT = 18600
    }
}
