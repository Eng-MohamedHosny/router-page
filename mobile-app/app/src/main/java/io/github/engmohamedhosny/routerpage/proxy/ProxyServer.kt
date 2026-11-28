package io.github.engmohamedhosny.routerpage.proxy

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal object Responses {
    /** The response for a [ProxyError]: its status, the error header and one line of text. */
    fun failure(
        output: OutputStream,
        error: ProxyError,
        status: Int = error.status,
        reason: String = error.reason,
        headOnly: Boolean = false,
    ) = error(output, status, reason, error.message, listOf(Header(ProxyError.HEADER, error.code)), headOnly)

    /** Every response of the proxy's own closes the connection. */
    fun error(
        output: OutputStream,
        status: Int,
        reason: String,
        text: String,
        extra: List<Header> = emptyList(),
        headOnly: Boolean = false,
    ) {
        val body = text.toByteArray(Charsets.UTF_8)
        HttpHead.write(
            output,
            "HTTP/1.1 $status $reason",
            extra + listOf(
                Header("Content-Type", "text/plain; charset=utf-8"),
                Header("Content-Length", body.size.toString()),
                Header("Cache-Control", "no-store"),
                Header("Connection", "close"),
                Header("Proxy-Connection", "close"),
            ),
        )
        if (!headOnly) output.write(body)
        output.flush()
    }
}

/** The proxy's time limits. Tests shorten them. */
data class ProxyTimeouts(
    val connectMillis: Int = 5_000,
    /** Each wait for the router on a forwarded request. */
    val readMillis: Int = 60_000,
    /** A forwarded request with no progress at all, including a blocked write. */
    val stallMillis: Long = 90_000,
    /** Each TLS ladder rung (see [TlsLadder]). */
    val rungMillis: Int = 3_000,
    /** A TLS tunnel with no bytes either way. */
    val tunnelIdleMillis: Long = Pipe.IDLE_TIMEOUT_MILLIS,
    /** A raw or WebSocket pipe with no bytes either way. */
    val upgradedIdleMillis: Long = Pipe.UPGRADED_IDLE_TIMEOUT_MILLIS,
)

/** What the request handlers share. */
internal class ProxyContext(
    val scope: Scope,
    val dialer: Dialer,
    val ladder: TlsLadder,
    val ca: EphemeralCa,
    val pin: SignInPin,
    val authGate: AuthGate,
    val failures: FailureLog,
    val listener: ProxyListener,
    val timeouts: ProxyTimeouts,
    private val pipes: ExecutorService,
    val scheduler: ScheduledExecutorService,
    val log: (String) -> Unit,
) {
    fun pipe(client: PipeEnd, server: PipeEnd, upgraded: Boolean) =
        Pipe(client, server, pipes, scheduler, timeouts.tunnelIdleMillis, timeouts.upgradedIdleMillis, upgraded)

    fun gatedMitmRelay(authority: Authority, client: PipeEnd, server: PipeEnd) =
        GatedMitmRelay(
            authority, client, server, authGate, pipes, scheduler,
            timeouts.tunnelIdleMillis, timeouts.upgradedIdleMillis, log,
        )
}

/**
 * The in-app proxy on 127.0.0.1 (plan §3). Blocking sockets on bounded pools. Every request needs
 * the per-launch proxy credential: on Android 17+ loopback is exempt from the local network
 * permission, so an open proxy would let any app on the phone reach the LAN. There is no
 * unauthenticated fallback.
 */
class ProxyServer(
    private val credentials: ProxyCredentials,
    scope: Scope,
    ca: EphemeralCa,
    private val log: (String) -> Unit,
    /** Called for every request that carried the right credential. */
    private val onAuthenticated: () -> Unit = {},
    /** Every upstream socket comes from here; the app passes `net.LanDialer`. */
    dialer: Dialer = DirectDialer,
    listener: ProxyListener = ProxyListener.NONE,
    timeouts: ProxyTimeouts = ProxyTimeouts(),
) : Closeable {

    private val scheduler = ScheduledThreadPoolExecutor(2, daemonThreads("rp-timer")).apply {
        removeOnCancelPolicy = true
    }
    val ladder = TlsLadder(scheduler, rungTimeoutMillis = timeouts.rungMillis, dialer = dialer)

    /** Armed by the sign-in orchestrator while credentials are on their way (plan §3.4). */
    val signInPin = SignInPin()

    private val authGate = AuthGate(log)

    private val connections: ExecutorService = boundedPool("rp-conn")
    private val pipes: ExecutorService = boundedPool("rp-pipe")
    private val acceptor = Executors.newSingleThreadExecutor(daemonThreads("rp-accept"))

    private val failures = FailureLog(listener, log)
    private val context =
        ProxyContext(scope, dialer, ladder, ca, signInPin, authGate, failures, listener, timeouts, pipes, scheduler, log)

    private lateinit var server: ServerSocket

    val port: Int get() = server.localPort

    /**
     * Marks [host] as having issued an HTTP auth challenge in this process (plan §18).
     * While unarmed, Basic/Digest `Authorization` headers to [host] are stripped.
     */
    fun noteAuthChallenge(host: String) = authGate.noteAuthChallenge(host)

    /** Authorizes [host] for the current session so Basic/Digest credentials pass through. */
    fun armAuth(host: String) = authGate.armAuth(host)

    /** Clears authorization for [host]; if [host] previously challenged, it becomes gated again. */
    fun disarmAuth(host: String) = authGate.disarmAuth(host)

    /** Closes all active and idle connections to [host] across every port (both directions). */
    fun closeTunnels(host: String) = authGate.closeTunnels(host)

    /** True when [host] is currently gated (has challenged in this process and is not armed). */
    fun isAuthGated(host: String): Boolean = authGate.isGated(host)

    /**
     * Why the latest attempt to reach `host:port` failed, or null when it did not. This is the only
     * way to learn why a `CONNECT` was refused: Chromium hides that response from the app.
     */
    fun lastFailure(host: String, port: Int): ProxyFailure? = failures.last(host, port)

    /** Binds an ephemeral loopback port and returns it. */
    fun start(): Int {
        // IPv4 loopback explicitly: the WebView is pointed at 127.0.0.1.
        server = ServerSocket(0, BACKLOG, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        acceptor.execute(::acceptLoop)
        return server.localPort
    }

    private fun acceptLoop() {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (e: SocketException) {
                break
            } catch (e: IOException) {
                continue
            }
            try {
                connections.execute { serve(client) }
            } catch (e: RejectedExecutionException) {
                client.closeQuietly()
            }
        }
    }

    private fun serve(client: Socket) {
        var reset = false
        try {
            client.soTimeout = HEAD_TIMEOUT_MILLIS
            client.tcpNoDelay = true
            val input = BufferedInputStream(client.getInputStream(), BUFFER_BYTES)
            val output = client.getOutputStream()
            val request = HttpHead.read(input) ?: return
            val parts = request.startLine.split(' ')
            if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) {
                Responses.error(output, 400, "Bad Request", "Not an HTTP/1 proxy request.")
                return
            }
            val (method, target) = parts
            val kind = if (method == "CONNECT") "CONNECT" else "forward"

            val authorization = request.first("Proxy-Authorization")
            if (!credentials.accepts(authorization)) {
                log("407 for $kind (${if (authorization == null) "no credential" else "wrong credential"})")
                Responses.error(
                    output, 407, "Proxy Authentication Required", "Proxy authentication required.",
                    listOf(Header("Proxy-Authenticate", "Basic realm=\"${credentials.realm}\"")),
                )
                return
            }
            onAuthenticated()

            if (method == "CONNECT") {
                ConnectHandler(context).handle(target, client, input)
            } else {
                reset = ForwardHandler(context).handle(request, method, target, client, input)
            }
        } catch (e: IOException) {
            log("connection ended: ${e.javaClass.simpleName}: ${e.message}")
        } catch (e: Exception) {
            log("connection failed: ${e.javaClass.name}: ${e.message}")
        } finally {
            if (!reset && !client.isClosed) closeGracefully(client)
        }
    }

    /**
     * Closing a socket with unread input sends a reset, which can destroy a response still in
     * flight, so finish our side first and briefly drain the rest.
     */
    private fun closeGracefully(client: Socket) {
        try {
            if (!client.isClosed && !client.isOutputShutdown) {
                client.shutdownOutput()
                client.soTimeout = DRAIN_TIMEOUT_MILLIS
                val sink = ByteArray(4096)
                var budget = BUFFER_BYTES
                while (budget > 0) {
                    val n = client.getInputStream().read(sink)
                    if (n < 0) break
                    budget -= n
                }
            }
        } catch (_: IOException) {
            // nothing left to protect
        } finally {
            client.closeQuietly()
        }
    }

    override fun close() {
        authGate.closeAll()
        if (::server.isInitialized) {
            try {
                server.close()
            } catch (_: IOException) {
                // already closed
            }
        }
        acceptor.shutdownNow()
        connections.shutdownNow()
        pipes.shutdownNow()
        scheduler.shutdownNow()
    }

    private companion object {
        const val BACKLOG = 64
        const val BUFFER_BYTES = 64 * 1024
        const val MAX_CONNECTIONS = 64
        const val HEAD_TIMEOUT_MILLIS = 30_000
        const val DRAIN_TIMEOUT_MILLIS = 500

        fun daemonThreads(name: String): ThreadFactory {
            val count = AtomicInteger()
            return ThreadFactory { task -> Thread(task, "$name-${count.incrementAndGet()}").apply { isDaemon = true } }
        }

        fun boundedPool(name: String): ExecutorService =
            ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue(), daemonThreads(name))
    }
}
