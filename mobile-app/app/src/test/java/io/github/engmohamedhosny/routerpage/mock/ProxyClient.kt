package io.github.engmohamedhosny.routerpage.mock

import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.DirectDialer
import io.github.engmohamedhosny.routerpage.proxy.EphemeralCa
import io.github.engmohamedhosny.routerpage.proxy.HttpHead
import io.github.engmohamedhosny.routerpage.proxy.ProxyCredentials
import io.github.engmohamedhosny.routerpage.proxy.ProxyListener
import io.github.engmohamedhosny.routerpage.proxy.ProxyServer
import io.github.engmohamedhosny.routerpage.proxy.ProxyTimeouts
import io.github.engmohamedhosny.routerpage.proxy.Scope
import java.io.BufferedInputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

class Reply(val head: HttpHead, val body: String) {
    val status: String get() = head.startLine

    /** The HTTP entity body: decodes `Transfer-Encoding: chunked` strictly, or returns [body] as-is. */
    val decodedBody: String
        get() {
            val te = head.first("Transfer-Encoding")?.trim()
            if (te == null || !te.equals("chunked", ignoreCase = true)) return body
            return decodeChunked(body)
        }
}

/** Decodes an HTTP/1.1 chunked body strictly; throws if the final `0\r\n\r\n` terminator is missing. */
fun decodeChunked(raw: String): String {
    val out = StringBuilder()
    var i = 0
    while (true) {
        val lineEnd = raw.indexOf("\r\n", i)
        check(lineEnd >= 0) { "truncated chunk size line in: ${raw.take(80)}" }
        val sizeText = raw.substring(i, lineEnd).substringBefore(';').trim()
        val size = sizeText.toInt(16)
        i = lineEnd + 2
        if (size == 0) {
            check(raw.startsWith("\r\n", i)) { "missing final CRLF after 0 chunk" }
            return out.toString()
        }
        check(i + size + 2 <= raw.length) { "truncated chunk payload (wanted $size bytes)" }
        out.append(raw, i, i + size)
        i += size
        check(raw[i] == '\r' && raw[i + 1] == '\n') { "missing CRLF after chunk payload" }
        i += 2
    }
}

/** A running proxy plus the client side the WebView would play, with JSSE as its TLS. */
class ProxyClient(
    val scope: Scope = Scope(allowLoopback = true),
    dialer: Dialer = DirectDialer,
    listener: ProxyListener = ProxyListener.NONE,
    timeouts: ProxyTimeouts = ProxyTimeouts(),
    log: (String) -> Unit = {},
) : Closeable {
    private val credentials = ProxyCredentials.random()
    val ca = EphemeralCa()
    val proxy = ProxyServer(credentials, scope, ca, log = log, dialer = dialer, listener = listener, timeouts = timeouts)
        .also { it.start() }

    @OptIn(ExperimentalEncodingApi::class)
    val auth: String = "Proxy-Authorization: Basic " +
        Base64.Default.encode("${credentials.username}:${credentials.password}".toByteArray()) + "\r\n"

    fun open(): Socket = Socket(InetAddress.getByName("127.0.0.1"), proxy.port).apply { soTimeout = 10_000 }

    /** One forwarded request; [headers] are extra CRLF-terminated lines. */
    fun forward(method: String, url: String, headers: String = "", body: String = ""): Reply =
        exchange("$method $url HTTP/1.1\r\nHost: x\r\n$auth$headers\r\n$body")

    fun exchange(request: String): Reply = open().use { socket ->
        socket.send(request)
        readReply(socket)
    }

    /** `CONNECT`, expecting the tunnel to open. */
    fun tunnel(authority: String): Socket {
        val socket = open()
        socket.send("CONNECT $authority HTTP/1.1\r\n$auth\r\n")
        // Without buffering past the proxy's answer.
        val head = HttpHead.read(socket.getInputStream())!!
        check(head.startLine == "HTTP/1.1 200 Connection Established") { head.startLine }
        return socket
    }

    /** A TLS tunnel through the proxy's MITM, handshake done. */
    fun tls(host: String, port: Int): SSLSocket {
        val socket = tunnel("$host:$port")
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(TrustAll), SecureRandom())
        return (context.socketFactory.createSocket(socket, host, port, true) as SSLSocket).apply { startHandshake() }
    }

    override fun close() = proxy.close()

    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}

/** ISO-8859-1 both ways, so every byte survives the round trip through a String. */
fun Socket.send(text: String) {
    getOutputStream().write(text.toByteArray(Charsets.ISO_8859_1))
    getOutputStream().flush()
}

/** A head and everything up to the end of the connection. */
fun readReply(socket: Socket): Reply {
    val input = BufferedInputStream(socket.getInputStream())
    val head = HttpHead.read(input) ?: error("closed without a reply")
    return Reply(head, input.readBytes().toString(Charsets.ISO_8859_1))
}
