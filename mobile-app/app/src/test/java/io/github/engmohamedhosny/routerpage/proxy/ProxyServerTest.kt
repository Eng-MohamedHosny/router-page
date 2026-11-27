package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The proxy end to end on the JVM, with JSSE standing in for the WebView. */
class ProxyServerTest {

    private val router = MockRouter()
    private val credentials = ProxyCredentials.random()
    private val ca = EphemeralCa()
    private val scope = Scope(allowLoopback = true)
    private val authenticated = AtomicInteger()
    private val proxy = ProxyServer(credentials, scope, ca, log = {}, onAuthenticated = { authenticated.incrementAndGet() })
        .also { it.start() }

    @After
    fun tearDown() {
        proxy.close()
        router.close()
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun auth(password: String = credentials.password) =
        "Proxy-Authorization: Basic " + Base64.Default.encode("${credentials.username}:$password".toByteArray()) + "\r\n"

    private fun open() = Socket(InetAddress.getByName("127.0.0.1"), proxy.port).apply { soTimeout = 10_000 }

    private fun Socket.send(text: String) {
        getOutputStream().write(text.toByteArray(Charsets.ISO_8859_1))
        getOutputStream().flush()
    }

    private fun exchange(request: String): Pair<HttpHead, String> = open().use { socket ->
        socket.send(request)
        val input = BufferedInputStream(socket.getInputStream())
        val head = HttpHead.read(input)!!
        head to input.readBytes().toString(Charsets.ISO_8859_1)
    }

    @Test
    fun `CONNECT and forward requests without the credential get a 407 with the realm`() {
        val requests = listOf(
            "CONNECT 127.0.0.1:${router.ports.https} HTTP/1.1\r\n\r\n",
            "GET http://127.0.0.1:${router.ports.http}/ HTTP/1.1\r\nHost: x\r\n\r\n",
            "GET http://127.0.0.1:${router.ports.http}/ HTTP/1.1\r\n${auth("wrong")}\r\n",
        )
        for (request in requests) {
            val (head, _) = exchange(request)
            assertEquals("HTTP/1.1 407 Proxy Authentication Required", head.startLine)
            assertEquals("Basic realm=\"${credentials.realm}\"", head.first("Proxy-Authenticate"))
            assertEquals("close", head.first("Connection"))
        }
        assertEquals(0, authenticated.get())
        assertTrue("nothing may reach the router", router.requests.isEmpty())
    }

    @Test
    fun `public targets are refused at once`() {
        for (request in listOf(
            "CONNECT 93.184.216.34:443 HTTP/1.1\r\n${auth()}\r\n",
            "GET http://8.8.8.8/ HTTP/1.1\r\n${auth()}\r\n",
            "CONNECT 169.254.1.1:443 HTTP/1.1\r\n${auth()}\r\n",
        )) {
            assertEquals("HTTP/1.1 403 Forbidden", exchange(request).first.startLine)
        }
    }

    @Test
    fun `loopback is refused without the test flag`() {
        scope.allowLoopback = false
        val (head, _) = exchange("CONNECT 127.0.0.1:${router.ports.https} HTTP/1.1\r\n${auth()}\r\n")
        assertEquals("HTTP/1.1 403 Forbidden", head.startLine)
    }

    @Test
    fun `forwarding returns the 307 untouched and keeps proxy headers off the LAN`() {
        val (head, _) = exchange(
            "GET http://127.0.0.1:${router.ports.http}/ HTTP/1.1\r\nHost: evil.example\r\n${auth()}" +
                "Proxy-Connection: keep-alive\r\nConnection: X-Drop-Me\r\nX-Drop-Me: 1\r\nX-Keep: 2\r\n\r\n",
        )

        assertEquals("HTTP/1.1 307 Temporary Redirect", head.startLine)
        assertEquals("https://127.0.0.1:${router.ports.https}/", head.first("Location"))
        val seen = router.requests.single().headers
        assertEquals("GET / HTTP/1.1", seen.startLine)
        assertEquals("127.0.0.1:${router.ports.http}", seen.first("Host"))
        assertNull(seen.first("Proxy-Authorization"))
        assertNull(seen.first("Proxy-Connection"))
        assertNull(seen.first("X-Drop-Me"))
        assertEquals("2", seen.first("X-Keep"))
        assertEquals("close", seen.first("Connection"))
    }

    @Test
    fun `CONNECT with a ClientHello is bridged TLS 1_2 to TLS 1_0`() {
        val socket = open()
        socket.send("CONNECT 127.0.0.1:${router.ports.https} HTTP/1.1\r\n${auth()}\r\n")
        // Read the proxy's answer without buffering past it.
        assertEquals("HTTP/1.1 200 Connection Established", HttpHead.read(socket.getInputStream())!!.startLine)

        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(TrustAll), SecureRandom())
        (context.socketFactory.createSocket(socket, "127.0.0.1", router.ports.https, true) as SSLSocket).use { tls ->
            tls.sslParameters = tls.sslParameters.apply { applicationProtocols = arrayOf("h2", "http/1.1") }
            tls.startHandshake()

            assertEquals("TLSv1.2", tls.session.protocol)
            assertEquals("TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256", tls.session.cipherSuite)
            assertEquals("http/1.1", tls.applicationProtocol)
            val leaf = tls.session.peerCertificates.first() as X509Certificate
            assertArrayEquals(ca.mintedDer("127.0.0.1"), leaf.encoded)

            // Keep-alive: two requests over the one tunnel, closed by the router's end.
            tls.outputStream.write(
                ("GET /xhr HTTP/1.1\r\nHost: m\r\n\r\n" +
                    "GET /sub.js HTTP/1.1\r\nHost: m\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            tls.outputStream.flush()
            val reply = tls.inputStream.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(reply, "xhr-ok" in reply && "window.__sub" in reply)
        }
    }

    @Test
    fun `CONNECT without a ClientHello is a raw pipe`() {
        open().use { socket ->
            socket.send("CONNECT 127.0.0.1:${router.ports.http} HTTP/1.1\r\n${auth()}\r\n")
            assertEquals("HTTP/1.1 200 Connection Established", HttpHead.read(socket.getInputStream())!!.startLine)
            socket.send("GET /xhr HTTP/1.1\r\nHost: m\r\nConnection: close\r\n\r\n")
            val reply = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(reply, reply.endsWith("xhr-ok"))
        }
    }

    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
