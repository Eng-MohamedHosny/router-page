package io.github.engmohamedhosny.routerpage.proxy

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Decrypted HTTP/1.x MITM relay used ONLY when the CONNECT host is gated at tunnel start
 * (plan §18). Every request on the connection (including keep-alive and pipelined requests) is
 * parsed with [HttpFraming]:
 * - Basic/Digest `Authorization` headers are stripped while the host is gated (Bearer/NTLM/custom
 *   stay);
 * - existing `Connection`/`Keep-Alive` tokens are stripped and `Connection: close` is injected on
 *   requests (except those carrying `Upgrade`) and on final non-1xx responses;
 * - a `101 Switching Protocols` response to an `Upgrade` request hands off both legs to a raw byte
 *   pump (preserving any already-buffered bytes);
 * - if the host becomes armed mid-connection, the current connection still closes after its
 *   response.
 *
 * Follows plan §16.1: one reader and one writer thread per TLS protocol; aborts close sockets only.
 */
internal class GatedMitmRelay(
    private val authority: Authority,
    private val client: PipeEnd,
    private val server: PipeEnd,
    private val authGate: AuthGate,
    private val executor: ExecutorService,
    private val scheduler: ScheduledExecutorService,
    private val idleTimeoutMillis: Long,
    private val upgradedIdleTimeoutMillis: Long,
    private val log: (String) -> Unit,
) {
    private class InFlight(
        val method: String,
        val hasUpgrade: Boolean,
        val clientWantsClose: Boolean,
    ) {
        val upgradeLatch = CountDownLatch(1)

        @Volatile
        var upgraded = false

        fun completeUpgrade(isUpgraded: Boolean) {
            upgraded = isUpgraded
            upgradeLatch.countDown()
        }
    }

    private val clientIn = BufferedInputStream(client.input, BUFFER_BYTES)
    private val serverIn = BufferedInputStream(server.input, BUFFER_BYTES)

    private val aborted = AtomicBoolean(false)
    private val stateLock = Any()
    private val queue = ArrayDeque<InFlight>()
    private var inFlightCount = 0
    private var clientDone = false
    private var serverDone = false

    @Volatile
    private var idleLimitMillis = idleTimeoutMillis

    @Volatile
    private var lastActivity = System.nanoTime()

    fun run() {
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
                    upstreamToDownstream()
                } finally {
                    other.countDown()
                }
            }
            downstreamToUpstream()
            other.await()
        } finally {
            watchdog.cancel(false)
            abort()
        }
    }

    private fun downstreamToUpstream() {
        var upgraded = false
        try {
            while (!aborted.get()) {
                val head = HttpHead.read(clientIn) ?: break
                touch()
                val parts = head.startLine.split(' ')
                if (parts.size < 3 || !parts[2].startsWith("HTTP/", ignoreCase = true)) {
                    abort()
                    return
                }
                val method = parts[0]
                val target = parts[1]
                val version = parts[2]
                val framing = try {
                    HttpFraming.requestFraming(head)
                } catch (_: FramingException) {
                    abort()
                    return
                }
                val hasUpgrade = head.all("Upgrade").any { it.isNotBlank() }
                val clientWantsClose = !hasUpgrade && messageWantsClose(version, head)
                val gated = isRequestGated(authority.host, head, target)

                val (rewritten, stripped) = rewriteRequestHeaders(head, stripAuth = gated, hasUpgrade = hasUpgrade)
                if (stripped) log("auth.strip ${authGate.canonical(authority.host)}")

                val entry = InFlight(method, hasUpgrade, clientWantsClose)
                val closedBeforeEnqueue = synchronized(stateLock) {
                    if (serverDone) {
                        true
                    } else {
                        queue.addLast(entry)
                        inFlightCount++
                        false
                    }
                }
                if (closedBeforeEnqueue) {
                    abort()
                    return
                }

                HttpHead.write(server.output, head.startLine, rewritten)
                server.output.flush()
                if (framing != BodyFraming.None) {
                    HttpFraming.relayBody(framing, clientIn, server.output, ::touch)
                }

                if (hasUpgrade) {
                    entry.upgradeLatch.await()
                    if (entry.upgraded) {
                        upgraded = true
                        break
                    }
                }
                if (clientWantsClose) break
            }

            if (upgraded) {
                pumpRaw(clientIn, server)
                return
            }

            val closeIdleUpstream = synchronized(stateLock) {
                clientDone = true
                inFlightCount == 0
            }
            if (closeIdleUpstream) {
                server.socket.closeQuietly()
            }
        } catch (_: IOException) {
            abort()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            abort()
        } catch (_: RuntimeException) {
            abort()
        } finally {
            synchronized(stateLock) { clientDone = true }
        }
    }

    private fun upstreamToDownstream() {
        var upgraded = false
        var current: InFlight? = null
        try {
            while (!aborted.get()) {
                val firstHead = HttpHead.read(serverIn) ?: break
                touch()
                val req = synchronized(stateLock) {
                    if (queue.isEmpty()) null else queue.removeFirst()
                } ?: run {
                    abort()
                    return
                }
                current = req

                var head = firstHead
                var status = HttpFraming.parseStatusLine(head.startLine) ?: run {
                    abort()
                    return
                }
                var interim = 0
                while (status.code in 100..199) {
                    if (status.code == 101) {
                        if (!req.hasUpgrade) {
                            abort()
                            return
                        }
                        HttpHead.write(client.output, head.startLine, head.headers)
                        client.output.flush()
                        idleLimitMillis = upgradedIdleTimeoutMillis
                        req.completeUpgrade(true)
                        current = null
                        upgraded = true
                        break
                    }
                    if (++interim > MAX_INTERIM) {
                        abort()
                        return
                    }
                    HttpHead.write(client.output, head.startLine, head.headers)
                    client.output.flush()
                    head = HttpHead.read(serverIn) ?: run {
                        abort()
                        return
                    }
                    touch()
                    status = HttpFraming.parseStatusLine(head.startLine) ?: run {
                        abort()
                        return
                    }
                }
                if (upgraded) break

                if (req.hasUpgrade) req.completeUpgrade(false)
                val framing = HttpFraming.responseFraming(req.method, status.code, head)
                val version = head.startLine.substringBefore(' ')
                val routerWantsClose = messageWantsClose(version, head)
                val rewritten = rewriteResponseHeaders(head)

                HttpHead.write(client.output, head.startLine, rewritten)
                client.output.flush()
                HttpFraming.relayBody(framing, serverIn, client.output, ::touch)

                val doneWithConn = synchronized(stateLock) {
                    inFlightCount--
                    current = null
                    framing == BodyFraming.UntilClose ||
                        req.clientWantsClose ||
                        routerWantsClose ||
                        !authGate.isGated(authority.host) ||
                        (clientDone && inFlightCount == 0)
                }
                if (doneWithConn) break
            }

            if (upgraded) {
                pumpRaw(serverIn, client)
                return
            }

            // Clean end: mark server done so no further requests are forwarded, close upstream,
            // send TLS close_notify + FIN to client, and allow a brief drain before hard close.
            finishServerState(current)
            current = null
            server.socket.closeQuietly()
            client.finishOutput()
            client.socket.shutdownOutput()
            scheduler.schedule({ abort() }, DRAIN_MILLIS, TimeUnit.MILLISECONDS)
        } catch (_: IOException) {
            abort()
        } catch (_: RuntimeException) {
            abort()
        } finally {
            finishServerState(current)
        }
    }

    private fun finishServerState(current: InFlight?) {
        current?.completeUpgrade(false)
        synchronized(stateLock) {
            serverDone = true
            while (queue.isNotEmpty()) queue.removeFirst().completeUpgrade(false)
        }
    }

    private fun pumpRaw(from: InputStream, to: PipeEnd) {
        val buffer = ByteArray(BUFFER_BYTES)
        try {
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                touch()
                to.output.write(buffer, 0, n)
                to.output.flush()
            }
            to.finishOutput()
            to.socket.shutdownOutput()
            scheduler.schedule({ abort() }, DRAIN_MILLIS, TimeUnit.MILLISECONDS)
        } catch (_: IOException) {
            abort()
        } catch (_: RuntimeException) {
            abort()
        }
    }

    private fun isRequestGated(connectHost: String, head: HttpHead, target: String): Boolean {
        if (authGate.isGated(connectHost)) return true
        val hostHeader = head.first("Host")
        if (hostHeader != null && authGate.isGated(hostHeader)) return true
        val targetHost = extractTargetHost(target)
        if (targetHost != null && authGate.isGated(targetHost)) return true
        return false
    }

    private fun touch() {
        lastActivity = System.nanoTime()
    }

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
        private const val MAX_INTERIM = 8

        internal fun rewriteRequestHeaders(
            head: HttpHead,
            stripAuth: Boolean,
            hasUpgrade: Boolean,
        ): Pair<List<Header>, Boolean> {
            val out = ArrayList<Header>(head.headers.size + 1)
            var stripped = false
            for (h in head.headers) {
                if (stripAuth && h.name.equals("Authorization", ignoreCase = true) && AuthGate.isGatedAuthScheme(h.value)) {
                    stripped = true
                    continue
                }
                if (h.name.equals("Keep-Alive", ignoreCase = true) || h.name.equals("Proxy-Connection", ignoreCase = true)) {
                    continue
                }
                if (h.name.equals("Connection", ignoreCase = true)) {
                    if (hasUpgrade) {
                        val tokens = h.value.split(',')
                            .map { it.trim() }
                            .filter {
                                it.isNotEmpty() &&
                                    !it.equals("keep-alive", ignoreCase = true) &&
                                    !it.equals("close", ignoreCase = true)
                            }
                        if (tokens.isNotEmpty()) out += Header(h.name, tokens.joinToString(", "))
                    }
                    continue
                }
                out += h
            }
            if (!hasUpgrade) out += Header("Connection", "close")
            return out to stripped
        }

        internal fun rewriteResponseHeaders(head: HttpHead): List<Header> {
            val out = ArrayList<Header>(head.headers.size + 1)
            for (h in head.headers) {
                if (h.name.equals("Connection", ignoreCase = true) ||
                    h.name.equals("Keep-Alive", ignoreCase = true) ||
                    h.name.equals("Proxy-Connection", ignoreCase = true)
                ) {
                    continue
                }
                out += h
            }
            out += Header("Connection", "close")
            return out
        }

        internal fun messageWantsClose(httpVersion: String, head: HttpHead): Boolean {
            val tokens = head.all("Connection")
                .flatMap { it.split(',') }
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            if ("close" in tokens) return true
            if (httpVersion.equals("HTTP/1.0", ignoreCase = true)) return "keep-alive" !in tokens
            return false
        }

        internal fun extractTargetHost(target: String): String? {
            val afterScheme = when {
                target.startsWith("http://", ignoreCase = true) -> target.substring(7)
                target.startsWith("https://", ignoreCase = true) -> target.substring(8)
                else -> return null
            }
            val end = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }.let {
                if (it < 0) afterScheme.length else it
            }
            val authority = afterScheme.substring(0, end).substringAfterLast('@')
            return authority.takeIf { it.isNotEmpty() }
        }
    }
}
