package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.TlsClientProtocol
import org.bouncycastle.tls.TlsFatalAlert
import org.bouncycastle.tls.TlsFatalAlertReceived
import org.bouncycastle.tls.crypto.TlsCrypto
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class RungAttempt(val rung: Int, val ok: Boolean, val millis: Long, val error: String? = null)

class UpstreamConnection(
    val socket: Socket,
    val protocol: TlsClientProtocol,
    val rung: Int,
    val version: String,
    val cipherSuite: String,
    val secureRenegotiation: Boolean,
    val certificateDer: ByteArray?,
    val attempts: List<RungAttempt>,
    val fromCache: Boolean,
) {
    fun describe(): String =
        "rung=$rung $version $cipherSuite rfc5746=$secureRenegotiation cached=$fromCache " +
            "attempts=" + attempts.joinToString(",") { "${it.rung}:${if (it.ok) "ok" else it.error}/${it.millis}ms" }
}

class LadderException(
    message: String,
    val attempts: List<RungAttempt>,
    val error: ProxyError = ProxyError.TLS_HANDSHAKE,
) : IOException(message)

/**
 * Connects to a router, stepping down the ladder until a handshake works (plan §3.4). Some routers
 * answer a ClientHello they dislike with silence, so each rung gives the router [rungTimeoutMillis]
 * to connect and to answer each time we wait for it. The limit deliberately measures the router's
 * silence, not wall-clock time: on a slow phone the first use of Bouncy Castle can take seconds,
 * which must not look like a router that dropped the ClientHello. A hard cap bounds a router that
 * trickles bytes. The winning rung is cached per (ip, port) and forgotten when it stops working.
 */
class TlsLadder(
    private val scheduler: ScheduledExecutorService,
    private val crypto: () -> TlsCrypto = { TlsCryptos.upstream },
    private val rungTimeoutMillis: Int = 3000,
    private val rungCapMillis: Int = 4 * rungTimeoutMillis,
    private val clock: () -> Long = System::nanoTime,
    private val dialer: Dialer = DirectDialer,
) {
    private val cache = ConcurrentHashMap<String, Int>()

    fun cachedRung(address: InetAddress, port: Int): Int? = cache[key(address, port)]

    fun remember(address: InetAddress, port: Int, rung: Int) {
        cache[key(address, port)] = rung
    }

    private fun key(address: InetAddress, port: Int) = "${address.hostAddress}|$port"

    /**
     * @param hostname what the user asked for. Only a DNS name may become SNI.
     */
    @Throws(IOException::class)
    fun connect(address: InetAddress, port: Int, hostname: String): UpstreamConnection {
        val sni = normalizeHost(hostname).takeUnless { isIpLiteral(it) }
        val attempts = ArrayList<RungAttempt>()
        var protocolVersionAlert = false

        fun attempt(id: Int, fromCache: Boolean): UpstreamConnection? {
            val started = clock()
            fun elapsed() = (clock() - started) / 1_000_000
            return try {
                handshake(address, port, sni, Rung.byId(id), attempts, fromCache, ::elapsed)
                    .also { cache[key(address, port)] = id }
            } catch (e: DialException) {
                // The TCP connection itself failed: no TLS setting can change that.
                attempts += RungAttempt(id, false, elapsed(), "tcp")
                throw LadderException(e.message ?: "cannot connect", attempts.toList(), e.error)
            } catch (e: Exception) {
                if (id == 1 && isProtocolVersionAlert(e)) protocolVersionAlert = true
                attempts += RungAttempt(id, false, elapsed(), describeError(e))
                null
            }
        }

        cache[key(address, port)]?.let { cached ->
            attempt(cached, fromCache = true)?.let { return it }
            cache.remove(key(address, port))
        }
        fun tried(id: Int) = attempts.any { it.rung == id }

        if (!tried(1)) attempt(1, false)?.let { return it }
        val rest = if (protocolVersionAlert) listOf(4, 2, 3) else listOf(2, 3)
        for (id in rest) {
            if (!tried(id)) attempt(id, false)?.let { return it }
        }
        throw LadderException(
            "all TLS rungs failed: " + attempts.joinToString { "${it.rung}:${it.error}" },
            attempts.toList(),
            // Silence on every rung is a router that does not answer, not one that refused us.
            if (attempts.all { it.error == "timeout" }) ProxyError.TIMEOUT else ProxyError.TLS_HANDSHAKE,
        )
    }

    private class RungTimeoutException : IOException("timeout")

    private fun handshake(
        address: InetAddress,
        port: Int,
        sni: String?,
        rung: Rung,
        attempts: MutableList<RungAttempt>,
        fromCache: Boolean,
        elapsed: () -> Long,
    ): UpstreamConnection {
        val dialed = AtomicReference<Socket>()
        val timedOut = AtomicBoolean(false)
        // Closing the socket is the only reliable way to abort a blocking handshake.
        val watchdog = scheduler.schedule(
            {
                timedOut.set(true)
                dialed.get()?.closeQuietly()
            },
            rungCapMillis.toLong(),
            TimeUnit.MILLISECONDS,
        )
        try {
            val socket = dialer.connect(address, port, rungTimeoutMillis, dialed::set)
            dialed.set(socket)
            socket.tcpNoDelay = true
            val client = LegacyTlsClient(crypto(), rung, sni)
            val protocol = TlsClientProtocol(socket.getInputStream(), socket.getOutputStream())
            socket.soTimeout = rungTimeoutMillis
            protocol.connect(client)
            if (timedOut.get()) throw RungTimeoutException()
            socket.soTimeout = 0
            attempts += RungAttempt(rung.id, true, elapsed())
            return UpstreamConnection(
                socket = socket,
                protocol = protocol,
                rung = rung.id,
                version = client.negotiatedVersion?.name ?: "unknown",
                cipherSuite = cipherSuiteName(client.negotiatedCipherSuite),
                secureRenegotiation = client.secureRenegotiation == true,
                certificateDer = client.serverCertificateDer,
                attempts = attempts.toList(),
                fromCache = fromCache,
            )
        } catch (e: Exception) {
            dialed.get()?.closeQuietly()
            val silent = generateSequence<Throwable>(e) { it.cause }.any { it is SocketTimeoutException }
            if (e !is DialException && (timedOut.get() || silent)) throw RungTimeoutException()
            throw e
        } finally {
            watchdog.cancel(false)
        }
    }

    private fun describeError(e: Throwable): String {
        if (e is RungTimeoutException) return "timeout"
        for (cause in generateSequence(e) { it.cause }) {
            if (cause is TlsFatalAlertReceived) return "alert-received:" + AlertDescription.getName(cause.alertDescription)
            if (cause is TlsFatalAlert) return "alert-sent:" + AlertDescription.getName(cause.alertDescription)
        }
        return e.javaClass.simpleName
    }

    private fun isProtocolVersionAlert(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
        (it is TlsFatalAlertReceived && it.alertDescription == AlertDescription.protocol_version) ||
            (it is TlsFatalAlert && it.alertDescription == AlertDescription.protocol_version)
    }
}

fun Socket.closeQuietly() {
    try {
        close()
    } catch (_: IOException) {
        // already closed
    }
}
