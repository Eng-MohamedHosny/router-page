package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.MockPorts
import io.github.engmohamedhosny.routerpage.mock.MockRouter
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class TlsLadderTest {

    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val scheduler = Executors.newScheduledThreadPool(1)
    private val closeables = ArrayList<AutoCloseable>()
    private val ladder = TlsLadder(scheduler, rungTimeoutMillis = 1500)

    @After
    fun tearDown() {
        closeables.forEach { it.close() }
        scheduler.shutdownNow()
    }

    private fun router(silent: ((io.github.engmohamedhosny.routerpage.mock.ClientHelloInfo) -> Boolean)? = null) =
        (if (silent == null) MockRouter(MockPorts()) else MockRouter(MockPorts(), silent)).also { closeables += it }

    private fun connect(port: Int) = ladder.connect(loopback, port, "127.0.0.1").also { c -> closeables += AutoCloseable { c.socket.close() } }

    @Test
    fun `rung 1 reaches a TLS 1_0 router without RFC 5746`() {
        val router = router()

        val connection = connect(router.ports.tls)

        assertEquals(1, connection.rung)
        assertEquals("TLS 1.0", connection.version)
        assertEquals("TLS_RSA_WITH_AES_256_CBC_SHA", connection.cipherSuite)
        assertFalse("the mock must not send renegotiation_info", connection.secureRenegotiation)
        assertArrayEquals(router.cert.certificate.encoded, connection.certificateDer)
        assertEquals(1, connection.attempts.size)
        assertEquals(1, ladder.cachedRung(loopback, router.ports.tls))

        // Application data round trip through the legacy channel.
        connection.protocol.outputStream.write("GET /xhr HTTP/1.1\r\nHost: m\r\nConnection: close\r\n\r\n".toByteArray())
        val reply = connection.protocol.inputStream.readBytes().toString(Charsets.ISO_8859_1)
        assertEquals("xhr-ok", reply.substringAfter("\r\n\r\n"))
    }

    @Test
    fun `rung 1 never offers TLS 1_3, so the blackhole answers`() {
        val router = router()

        val connection = connect(router.ports.https)

        assertEquals(1, connection.rung)
        assertEquals(0, router.blackholed.get())
    }

    @Test
    fun `a stale TLS 1_3 rung hits the blackhole and falls back`() {
        val router = router()
        ladder.remember(loopback, router.ports.https, 4)

        val connection = connect(router.ports.https)

        assertEquals(1, router.blackholed.get())
        assertEquals(listOf(4 to "timeout", 1 to null), connection.attempts.map { it.rung to it.error })
        assertEquals(1, ladder.cachedRung(loopback, router.ports.https))
    }

    @Test
    fun `silence on rung 1 is survived by stepping down to TLS 1_0`() {
        // This router goes quiet whenever the ClientHello's version field is above TLS 1.0.
        val router = router { it.legacyVersion > 0x0301 }

        val connection = connect(router.ports.https)

        assertEquals(2, connection.rung)
        assertEquals(listOf(1 to "timeout", 2 to null), connection.attempts.map { it.rung to it.error })
    }

    @Test
    fun `a 3DES-only router connects`() {
        val router = router()

        val connection = connect(router.ports.tripleDes)

        assertEquals("TLS_RSA_WITH_3DES_EDE_CBC_SHA", connection.cipherSuite)
    }

    @Test
    fun `a protocol_version alert on rung 1 tries TLS 1_3 next`() {
        // Answers every ClientHello with a fatal protocol_version alert.
        val server = ServerSocket(0, 10, loopback).also { closeables += it }
        thread(isDaemon = true) {
            while (!server.isClosed) {
                runCatching {
                    server.accept().use { socket ->
                        socket.getInputStream().read(ByteArray(4096))
                        socket.getOutputStream().write(byteArrayOf(0x15, 0x03, 0x01, 0x00, 0x02, 0x02, 70))
                        socket.getOutputStream().flush()
                        Thread.sleep(50)
                    }
                }
            }
        }

        val failure = assertThrows(LadderException::class.java) { ladder.connect(loopback, server.localPort, "127.0.0.1") }

        assertEquals(listOf(1, 4, 2, 3), failure.attempts.map { it.rung })
    }

    @Test
    fun `a refused TCP connection fails at once instead of trying every rung`() {
        val port = ServerSocket(0, 1, loopback).use { it.localPort }

        val failure = assertThrows(LadderException::class.java) { ladder.connect(loopback, port, "127.0.0.1") }

        assertEquals(1, failure.attempts.size)
    }
}
