package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.mock.ProxyClient
import io.github.engmohamedhosny.routerpage.mock.ScriptedServer
import io.github.engmohamedhosny.routerpage.mock.send
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Idle timeouts and coupled teardown of the pipes. */
class PipeTest {

    private val executor = Executors.newCachedThreadPool()
    private val scheduler = Executors.newScheduledThreadPool(1)
    private val closeables = ArrayList<AutoCloseable>()

    @After
    fun tearDown() {
        closeables.forEach { it.close() }
        executor.shutdownNow()
        scheduler.shutdownNow()
    }

    /** Two connected loopback sockets. */
    private fun pair(): Pair<Socket, Socket> = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
        val near = Socket(server.inetAddress, server.localPort)
        val far = server.accept()
        closeables += near
        closeables += far
        near.soTimeout = 5_000
        far.soTimeout = 5_000
        near to far
    }

    private class Wired(val webView: Socket, val router: Socket)

    private fun pipe(idle: Long, upgradedIdle: Long, upgraded: Boolean): Wired {
        val (webView, proxyClientSide) = pair()
        val (proxyServerSide, router) = pair()
        thread(isDaemon = true) {
            Pipe(
                PipeEnd(proxyClientSide.getInputStream(), proxyClientSide.getOutputStream(), proxyClientSide),
                PipeEnd(proxyServerSide.getInputStream(), proxyServerSide.getOutputStream(), proxyServerSide),
                executor, scheduler, idle, upgradedIdle, upgraded,
            ).run()
        }
        return Wired(webView, router)
    }

    /** True when the other end closed within [millis]. */
    private fun closedWithin(socket: Socket, millis: Int): Boolean {
        socket.soTimeout = millis
        return try {
            socket.getInputStream().read() < 0
        } catch (_: SocketTimeoutException) {
            false
        } catch (_: IOException) {
            true
        }
    }

    private fun exchange(from: Socket, to: Socket, text: String) {
        from.send(text)
        val got = ByteArray(text.length)
        var done = 0
        while (done < got.size) done += to.getInputStream().read(got, done, got.size - done).also { check(it > 0) }
        assertEquals(text, String(got))
    }

    @Test
    fun `an idle upgraded pipe is torn down on both sides`() {
        val wired = pipe(idle = 60_000, upgradedIdle = 200, upgraded = true)

        assertTrue(closedWithin(wired.webView, 3_000))
        assertTrue(closedWithin(wired.router, 3_000))
    }

    @Test
    fun `bytes in either direction keep an upgraded pipe alive`() {
        val wired = pipe(idle = 60_000, upgradedIdle = 600, upgraded = true)

        repeat(6) {
            Thread.sleep(200)
            if (it % 2 == 0) exchange(wired.webView, wired.router, "ping") else exchange(wired.router, wired.webView, "pong")
        }

        assertTrue(closedWithin(wired.webView, 3_000))
    }

    @Test
    fun `a tunnel that is not upgraded gets the longer limit`() {
        val wired = pipe(idle = 60_000, upgradedIdle = 200, upgraded = false)
        exchange(wired.router, wired.webView, "HTTP/1.1 200 OK\r\n\r\n")

        assertTrue(!closedWithin(wired.webView, 800))
    }

    @Test
    fun `a 101 answer turns a tunnel into an upgraded pipe`() {
        val wired = pipe(idle = 60_000, upgradedIdle = 200, upgraded = false)
        exchange(wired.router, wired.webView, "HTTP/1.1 101 Switching Protocols\r\n\r\n")

        assertTrue(closedWithin(wired.webView, 3_000))
    }

    @Test
    fun `one side closing takes the other down`() {
        val wired = pipe(idle = 60_000, upgradedIdle = 60_000, upgraded = true)

        wired.router.close()

        assertTrue(closedWithin(wired.webView, 5_000))
    }

    @Test
    fun `the proxy applies the idle limit to a raw CONNECT`() {
        val server = ScriptedServer.silent().also { closeables += it }
        val client = ProxyClient(timeouts = ProxyTimeouts(upgradedIdleMillis = 300)).also { closeables += it }

        client.tunnel("127.0.0.1:${server.port}").use { socket ->
            socket.send("GET /ws HTTP/1.1\r\n\r\n")
            assertTrue(closedWithin(socket, 5_000))
        }
    }
}
