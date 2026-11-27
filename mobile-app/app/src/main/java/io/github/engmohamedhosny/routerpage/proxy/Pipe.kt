package io.github.engmohamedhosny.routerpage.proxy

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One side of a pipe. The streams may be TLS streams; [socket] is what gets closed. */
class PipeEnd(
    val input: InputStream,
    val output: OutputStream,
    val socket: Socket,
    /** Called by the writer thread when the other side finished cleanly (e.g. close_notify). */
    val finishOutput: () -> Unit = {},
)

/**
 * Copies bytes both ways with exactly one reader and one writer thread per direction. A pipe is
 * aborted by closing the underlying sockets, never by closing a TLS protocol from another thread
 * (plan §16.1). When one direction ends or fails, both sides are torn down together, so a hung
 * router cannot hold a pool thread for ever (plan §3.2).
 *
 * A pipe with no bytes in either direction is torn down too. Upgraded pipes (raw tunnels, and a
 * tunnel whose router answers `101`) get [upgradedIdleTimeoutMillis], the rest [idleTimeoutMillis].
 */
class Pipe(
    private val client: PipeEnd,
    private val server: PipeEnd,
    private val executor: ExecutorService,
    private val scheduler: ScheduledExecutorService,
    private val idleTimeoutMillis: Long = IDLE_TIMEOUT_MILLIS,
    private val upgradedIdleTimeoutMillis: Long = UPGRADED_IDLE_TIMEOUT_MILLIS,
    upgraded: Boolean = false,
) {
    private val aborted = AtomicBoolean(false)

    @Volatile private var idleLimitMillis = if (upgraded) upgradedIdleTimeoutMillis else idleTimeoutMillis

    @Volatile private var lastActivity = System.nanoTime()

    /** Blocks until both directions are done. */
    fun run() {
        // A socket read timeout would also kill the quiet side of a long download, so idleness is
        // judged across both directions instead.
        client.socket.soTimeout = 0
        server.socket.soTimeout = 0
        val check = (minOf(idleTimeoutMillis, upgradedIdleTimeoutMillis) / 4).coerceIn(10, IDLE_CHECK_MILLIS)
        val watchdog = scheduler.scheduleWithFixedDelay(
            { if ((System.nanoTime() - lastActivity) / 1_000_000 > idleLimitMillis) abort() },
            check, check, TimeUnit.MILLISECONDS,
        )
        val other = CountDownLatch(1)
        try {
            executor.execute {
                try {
                    copy(server, client)
                } finally {
                    other.countDown()
                }
            }
            copy(client, server)
            other.await()
        } finally {
            watchdog.cancel(false)
            abort()
        }
    }

    private fun copy(from: PipeEnd, to: PipeEnd) {
        val buffer = ByteArray(BUFFER_BYTES)
        var firstFromRouter = from === server
        try {
            while (true) {
                val n = from.input.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                lastActivity = System.nanoTime()
                if (firstFromRouter) {
                    firstFromRouter = false
                    if (isSwitchingProtocols(buffer, n)) idleLimitMillis = upgradedIdleTimeoutMillis
                }
                to.output.write(buffer, 0, n)
                to.output.flush()
            }
            // Clean end: pass it on, then give the other direction a moment to drain.
            to.finishOutput()
            to.socket.shutdownOutput()
            scheduler.schedule({ abort() }, DRAIN_MILLIS, TimeUnit.MILLISECONDS)
        } catch (_: IOException) {
            abort()
        } catch (_: RuntimeException) {
            abort()
        }
    }

    /** `HTTP/1.x 101`: a WebSocket (wss://) inside a TLS tunnel. */
    private fun isSwitchingProtocols(bytes: ByteArray, length: Int): Boolean =
        length >= 12 && String(bytes, 0, 12, Charsets.ISO_8859_1).let { it.startsWith("HTTP/1.") && it.endsWith(" 101") }

    private fun abort() {
        if (aborted.compareAndSet(false, true)) {
            client.socket.closeQuietly()
            server.socket.closeQuietly()
        }
    }

    companion object {
        private const val BUFFER_BYTES = 64 * 1024
        private const val DRAIN_MILLIS = 3_000L
        private const val IDLE_CHECK_MILLIS = 10_000L

        const val IDLE_TIMEOUT_MILLIS = 5L * 60 * 1000
        const val UPGRADED_IDLE_TIMEOUT_MILLIS = 120L * 1000
    }
}
