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
import java.security.MessageDigest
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

    /** HTTP Digest (MD5, qop=auth): plain http answers 307 to https on the same port. */
    DIGEST,

    /** HTTP Digest (MD5, qop=auth) on plain http only. */
    DIGEST_PLAIN,

    /**
     * Keep-alive router over https (with http -> 307 -> https): `GET /` is public 200 OK and
     * ignores `Connection: close` (like the real HG531); `GET /admin` requires HTTP Basic.
     */
    BASIC_KEEP_ALIVE,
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
    private val nonce = "rp-nonce-${System.nanoTime()}"

    val port: Int get() = server.localPort

    private val tls = kind == MockKind.HG531 ||
        kind == MockKind.ZYXEL ||
        kind == MockKind.BASIC ||
        kind == MockKind.DIGEST ||
        kind == MockKind.BASIC_KEEP_ALIVE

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
            if (kind != MockKind.BASIC_KEEP_ALIVE && head.first("Connection").equals("close", ignoreCase = true)) {
                socket.soTimeout = LINGER_MILLIS
            }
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

        // like the HG531 and a Basic/Digest router that insist on https
        if (!secure && (kind == MockKind.HG531 || kind == MockKind.BASIC || kind == MockKind.DIGEST || kind == MockKind.BASIC_KEEP_ALIVE)) {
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

            MockKind.DIGEST, MockKind.DIGEST_PLAIN -> {
                if (path != "/") return notFound()
                val authorization = head.first("Authorization")
                if (authorization != null) received()
                if (authorization != null && digestMatches(method, path, authorization)) {
                    html(SignInPages.DIGEST_HOME)
                } else {
                    html(
                        "<title>401</title>router says 401", "401 Unauthorized",
                        listOf(Header("WWW-Authenticate", "Digest realm=\"$realm\", qop=\"auth\", nonce=\"$nonce\", opaque=\"rp-opaque\"")),
                    )
                }
            }

            MockKind.BASIC_KEEP_ALIVE -> {
                val ka = Header("Connection", "Keep-Alive")
                when (path) {
                    "/" -> html(SignInPages.KEEP_ALIVE_INDEX, extra = listOf(ka))
                    "/admin" -> {
                        val authorization = head.first("Authorization")
                        if (authorization != null) received()
                        val expected = "Basic " + Base64.getEncoder()
                            .encodeToString("${MockSignIn.USER}:${MockSignIn.PASSWORD}".toByteArray())
                        if (authorization == expected) {
                            html(SignInPages.BASIC_HOME, extra = listOf(ka))
                        } else {
                            html(
                                "<title>401</title>router says 401", "401 Unauthorized",
                                listOf(Header("WWW-Authenticate", "Basic realm=\"$realm\""), ka),
                            )
                        }
                    }
                    else -> notFound()
                }
            }
        }
    }

    private fun digestMatches(method: String, path: String, authorization: String): Boolean {
        if (!authorization.trimStart().startsWith("Digest", ignoreCase = true)) return false
        val params = parseDigestParams(authorization.trimStart().substringAfter(' ', ""))
        if (params["username"] != MockSignIn.USER) return false
        if (params["realm"] != realm) return false
        if (params["nonce"] != nonce) return false
        val uri = params["uri"] ?: path
        val ha1 = md5Hex("${MockSignIn.USER}:$realm:${MockSignIn.PASSWORD}")
        val ha2 = md5Hex("$method:$uri")
        val qop = params["qop"]
        val expected = if (qop != null) {
            val nc = params["nc"] ?: return false
            val cnonce = params["cnonce"] ?: return false
            md5Hex("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
        } else {
            md5Hex("$ha1:$nonce:$ha2")
        }
        return params["response"]?.equals(expected, ignoreCase = true) == true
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

    companion object {
        private const val TLS_HANDSHAKE = 0x16
        private const val LINGER_MILLIS = 2_000

        /** Parses key=value / key="value" parameters from a Digest challenge or Authorization header. */
        fun parseDigestParams(text: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            val n = text.length
            var i = 0
            while (i < n) {
                while (i < n && (text[i] == ' ' || text[i] == '\t' || text[i] == ',')) i++
                if (i >= n) break
                val keyStart = i
                while (i < n && text[i] != '=' && text[i] != ',' && text[i] != ' ' && text[i] != '\t') i++
                val key = text.substring(keyStart, i).lowercase()
                while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
                if (i >= n || text[i] != '=') {
                    while (i < n && text[i] != ',') i++
                    continue
                }
                i++ // '='
                while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
                val value = if (i < n && text[i] == '"') {
                    i++
                    val sb = StringBuilder()
                    while (i < n) {
                        val c = text[i++]
                        if (c == '\\' && i < n) sb.append(text[i++])
                        else if (c == '"') break
                        else sb.append(c)
                    }
                    sb.toString()
                } else {
                    val valStart = i
                    while (i < n && text[i] != ',' && text[i] != ' ' && text[i] != '\t') i++
                    text.substring(valStart, i)
                }
                if (key.isNotEmpty()) out[key] = value
            }
            return out
        }

        /** Computes a valid RFC 2617/7616 MD5 Digest `Authorization` header value from a challenge. */
        fun digestAuthorization(
            method: String,
            uri: String,
            challenge: String,
            user: String = MockSignIn.USER,
            password: String = MockSignIn.PASSWORD,
            cnonce: String = "0a4f113b",
            nc: String = "00000001",
        ): String {
            val params = parseDigestParams(challenge.trimStart().substringAfter(' ', ""))
            val realm = params["realm"] ?: ""
            val nonce = params["nonce"] ?: ""
            val qop = params["qop"]?.split(',')?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
            val opaque = params["opaque"]
            val ha1 = md5Hex("$user:$realm:$password")
            val ha2 = md5Hex("$method:$uri")
            val response = if (qop != null) {
                md5Hex("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
            } else {
                md5Hex("$ha1:$nonce:$ha2")
            }
            val parts = mutableListOf(
                "username=\"$user\"",
                "realm=\"$realm\"",
                "nonce=\"$nonce\"",
                "uri=\"$uri\"",
            )
            if (qop != null) {
                parts += "qop=$qop"
                parts += "nc=$nc"
                parts += "cnonce=\"$cnonce\""
            }
            parts += "response=\"$response\""
            if (opaque != null) parts += "opaque=\"$opaque\""
            return "Digest " + parts.joinToString(", ")
        }

        private fun md5Hex(input: String): String =
            MessageDigest.getInstance("MD5")
                .digest(input.toByteArray(Charsets.ISO_8859_1))
                .joinToString("") { "%02x".format(it) }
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
    val digest = SignInMock("digest", MockKind.DIGEST, port(6), log)
    val digestPlain = SignInMock("digestplain", MockKind.DIGEST_PLAIN, port(7), log)
    val basicKeepAlive = SignInMock("basickeepalive", MockKind.BASIC_KEEP_ALIVE, port(8), log)
    val basicAltPort = SignInMock("basicaltport", MockKind.BASIC, port(10), log)

    private val all = listOf(
        hg531, zyxel, plain, basic, basicBad, basicPlain, digest, digestPlain, basicKeepAlive, basicAltPort,
    )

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
        /**
         * hg531 18600, zyxel 18601, plain 18602, basic 18603, basicbad 18604, basicplain 18605,
         * digest 18606, digestplain 18607, basickeepalive 18608, control 18609, basicaltport 18610
         */
        const val BASE_PORT = 18600
    }
}
