package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.Reply
import io.github.engmohamedhosny.routerpage.mock.ScriptedServer
import io.github.engmohamedhosny.routerpage.mock.readReply
import io.github.engmohamedhosny.routerpage.mock.send
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList

/** The typed failures the UI maps to error pages, wherever they happen. */
class ProxyErrorTest {

    private val closeables = ArrayList<AutoCloseable>()
    private val failures = CopyOnWriteArrayList<ProxyFailure>()
    private val listener = object : ProxyListener {
        override fun onFailure(failure: ProxyFailure) {
            failures += failure
        }
    }

    @After
    fun tearDown() = closeables.forEach { it.close() }

    private fun client(
        scope: Scope = Scope(allowLoopback = true),
        dialer: Dialer = DirectDialer,
        timeouts: ProxyTimeouts = ProxyTimeouts(),
    ) = ProxyClient(scope, dialer, listener, timeouts).also { closeables += it }

    private fun silent() = ScriptedServer.silent().also { closeables += it }

    private fun closedPort() = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun assertError(code: String, status: Int, reply: Reply) {
        assertEquals(code, reply.head.first(ProxyError.HEADER))
        assertEquals("$status", reply.status.split(' ')[1])
        assertEquals("text/plain; charset=utf-8", reply.head.first("Content-Type"))
        assertEquals(reply.head.first("Content-Length")!!.toInt(), reply.body.length)
    }

    private fun connectReply(client: ProxyClient, authority: String) =
        client.exchange("CONNECT $authority HTTP/1.1\r\n${client.auth}\r\n")

    /** A request through the TLS tunnel, after the downstream handshake worked. */
    private fun insideTls(client: ProxyClient, port: Int, method: String = "GET"): Reply =
        client.tls("127.0.0.1", port).use { tls ->
            tls.send("$method / HTTP/1.1\r\nHost: r\r\n\r\n")
            readReply(tls)
        }

    private fun insideRaw(client: ProxyClient, port: Int): Reply = client.tunnel("127.0.0.1:$port").use { socket ->
        socket.send("GET /ws HTTP/1.1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n")
        readReply(socket)
    }

    private fun failingDialer(error: ProxyError) = object : Dialer {
        override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket =
            throw DialException(error, "test")
    }

    @Test
    fun `out of scope, for CONNECT and forward`() {
        val client = client()

        assertError("out-of-scope", 403, connectReply(client, "93.184.216.34:443"))
        assertError("out-of-scope", 403, client.forward("GET", "http://8.8.8.8/"))

        assertEquals(ProxyError.OUT_OF_SCOPE, client.proxy.lastFailure("93.184.216.34", 443)?.error)
        assertEquals(ProxyError.OUT_OF_SCOPE, client.proxy.lastFailure("8.8.8.8", 80)?.error)
        assertEquals(listOf(443, 80), failures.map { it.port })
    }

    @Test
    fun `dns, for CONNECT and forward`() {
        val client = client(Scope({ throw UnknownHostException(it) }))

        assertError("dns", 502, connectReply(client, "Router.Home:443"))
        assertError("dns", 502, client.forward("GET", "http://router.home/"))

        // Hosts are compared normalised.
        assertEquals(ProxyError.DNS, client.proxy.lastFailure("ROUTER.home.", 443)?.error)
    }

    @Test
    fun `no LAN network, found while resolving`() {
        val client = client(Scope({ throw DialException(ProxyError.NO_LAN_NETWORK, "none") }))

        assertError("no-lan-network", 502, connectReply(client, "router.home:443"))
        assertError("no-lan-network", 502, client.forward("GET", "http://router.home/"))
    }

    @Test
    fun `a dialer failure keeps its code on every path`() {
        for (error in listOf(ProxyError.VPN_LOCKDOWN, ProxyError.NO_LAN_NETWORK, ProxyError.UNREACHABLE)) {
            val client = client(dialer = failingDialer(error))

            assertError(error.code, 502, client.forward("GET", "http://127.0.0.1:81/"))
            assertError(error.code, 502, insideTls(client, 443))
            assertError(error.code, 502, insideRaw(client, 82))
            assertEquals(error, client.proxy.lastFailure("127.0.0.1", 443)?.error)
        }
    }

    @Test
    fun `a closed port is unreachable on every path`() {
        val client = client()
        val port = closedPort()

        assertError("unreachable", 502, client.forward("GET", "http://127.0.0.1:$port/"))
        assertError("unreachable", 502, insideTls(client, port))
        assertError("unreachable", 502, insideRaw(client, port))
    }

    @Test
    fun `a router that says nothing is a timeout`() {
        val client = client(timeouts = ProxyTimeouts(readMillis = 500, rungMillis = 300))
        val server = silent()

        assertError("timeout", 504, client.forward("GET", "${server.url}/"))
        // Inside a tunnel every error is a 502.
        assertError("timeout", 502, insideTls(client, server.port))
    }

    @Test
    fun `a router that refuses every handshake is tls-handshake`() {
        // A fatal handshake_failure alert for every ClientHello.
        val server = ScriptedServer { input, output ->
            input.read(ByteArray(4096))
            output.write(byteArrayOf(0x15, 0x03, 0x01, 0x00, 0x02, 0x02, 40))
            output.flush()
            Thread.sleep(50)
        }.also { closeables += it }

        assertError("tls-handshake", 502, insideTls(client(), server.port))
    }

    @Test
    fun `a HEAD gets the error without a body`() {
        val client = client()
        val port = closedPort()

        for (reply in listOf(client.forward("HEAD", "http://127.0.0.1:$port/"), insideTls(client, port, "HEAD"))) {
            assertEquals("unreachable", reply.head.first(ProxyError.HEADER))
            assertEquals("", reply.body)
        }
    }

    @Test
    fun `a success forgets the earlier failure`() {
        val router = MockRouter().also { closeables += it }
        var fail = true
        val client = client(
            dialer = object : Dialer {
                override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit) =
                    if (fail) throw DialException(ProxyError.UNREACHABLE, "down")
                    else DirectDialer.connect(address, port, timeoutMillis, onSocket)
            },
        )
        assertError("unreachable", 502, insideTls(client, router.ports.tls))

        fail = false
        client.tls("127.0.0.1", router.ports.tls).use { tls ->
            tls.send("GET /xhr HTTP/1.1\r\nHost: r\r\nConnection: close\r\n\r\n")
            assertEquals("xhr-ok", readReply(tls).body)
        }

        assertNull(client.proxy.lastFailure("127.0.0.1", router.ports.tls))
    }

    @Test
    fun `codes are stable`() {
        assertEquals(
            listOf(
                "out-of-scope", "dns", "unreachable", "timeout", "tls-handshake", "vpn-lockdown",
                "no-lan-network", "pin-mismatch", "bad-response",
            ),
            ProxyError.entries.map { it.code },
        )
        assertEquals(ProxyError.PIN_MISMATCH, ProxyError.fromCode("pin-mismatch"))
        assertNull(ProxyError.fromCode(null))
    }
}
