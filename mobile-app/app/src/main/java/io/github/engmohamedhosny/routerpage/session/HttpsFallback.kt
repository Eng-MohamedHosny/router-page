package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.proxy.DialException
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.ScopeDecision
import io.github.engmohamedhosny.routerpage.proxy.TlsCryptos
import io.github.engmohamedhosny.routerpage.proxy.TlsLadder
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.web.RouterError
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.tls.crypto.TlsCrypto

/** Eligible target for a one-time plain-HTTP -> HTTPS fallback. */
data class HttpsFallbackCandidate(
    val host: String,
    val httpsUrl: String,
)

/**
 * Pure decision rules for the one-time automatic HTTPS fallback when a plain-HTTP router page
 * fails with `bad-response` (e.g. `net::ERR_CONTENT_LENGTH_MISMATCH` on embedded ZTE servers).
 */
object HttpsFallback {
    const val BAD_RESPONSE_CODE = "bad-response"
    const val DEFAULT_HTTPS_PORT = 443
    const val DEFAULT_PROBE_TIMEOUT_MS = 3_000L
    const val DEFAULT_RUNG_TIMEOUT_MS = 1_200

    const val EVENT_TRIED = "load.https_fallback.tried"
    const val EVENT_OK = "load.https_fallback.ok"
    const val EVENT_SKIPPED = "load.https_fallback.skipped"

    /**
     * Returns the host and `https://` URL to probe and load if this failed main-frame request
     * qualifies for a one-time fallback, or `null` otherwise.
     *
     * Qualifies only when:
     * - [attempted] is `false` (at most one attempt per open)
     * - [error].code is `"bad-response"`
     * - [method] is `"GET"` (case-insensitive)
     * - [url] uses `http://` with no explicit port or port 80 (and no userinfo/backslash)
     */
    fun candidate(
        url: String,
        method: String?,
        error: RouterError,
        attempted: Boolean,
    ): HttpsFallbackCandidate? {
        if (attempted) return null
        if (!error.code.equals(BAD_RESPONSE_CODE, ignoreCase = true)) return null
        if (method?.trim()?.equals("GET", ignoreCase = true) != true) return null

        val raw = url.trim()
        if (!raw.startsWith("http://", ignoreCase = true)) return null
        val afterScheme = raw.substring("http://".length)
        val suffixIdx = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = if (suffixIdx < 0) afterScheme else afterScheme.substring(0, suffixIdx)
        if ('@' in authority || '\\' in authority) return null

        val (host, explicitPort) = Origin.splitAuthority(authority) ?: return null
        if (explicitPort != null && explicitPort != 80) return null

        val suffix = if (suffixIdx < 0) "" else afterScheme.substring(suffixIdx)
        val httpsUrl = Origin("https", host, DEFAULT_HTTPS_PORT).toString() + suffix
        return HttpsFallbackCandidate(host = host, httpsUrl = httpsUrl)
    }
}

/**
 * Actively probes `host:port` (default 443) for TLS negotiation using [TlsLadder] over the app's
 * [Scope] and [Dialer]. Always performs a live handshake on [dispatcher] (`Dispatchers.IO`),
 * closes the socket before returning, and bounds total time to [timeoutMillis] (≤ 3 s).
 */
class HttpsFallbackProber(
    private val scope: Scope,
    private val dialer: Dialer,
    private val sharedLadder: TlsLadder? = null,
    private val port: Int = HttpsFallback.DEFAULT_HTTPS_PORT,
    private val timeoutMillis: Long = HttpsFallback.DEFAULT_PROBE_TIMEOUT_MS,
    private val rungTimeoutMillis: Int = HttpsFallback.DEFAULT_RUNG_TIMEOUT_MS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scheduler: ScheduledExecutorService = defaultScheduler,
    private val crypto: () -> TlsCrypto = { TlsCryptos.upstream },
) {
    suspend fun probe(host: String): Boolean {
        val cancelled = AtomicBoolean(false)
        val activeSocket = AtomicReference<Socket?>()
        fun abort() {
            if (cancelled.compareAndSet(false, true)) {
                activeSocket.getAndSet(null)?.closeQuietly()
            }
        }

        val guardedDialer = object : Dialer {
            override fun connect(
                address: InetAddress,
                port: Int,
                timeoutMillis: Int,
                onSocket: (Socket) -> Unit,
            ): Socket {
                if (cancelled.get()) throw DialException(ProxyError.UNREACHABLE, "probe cancelled")
                val socket = dialer.connect(address, port, timeoutMillis) { sock ->
                    activeSocket.set(sock)
                    onSocket(sock)
                    if (cancelled.get()) sock.closeQuietly()
                }
                activeSocket.set(socket)
                if (cancelled.get()) {
                    socket.closeQuietly()
                    throw DialException(ProxyError.UNREACHABLE, "probe cancelled")
                }
                return socket
            }
        }

        val effectiveTimeout = timeoutMillis.coerceIn(1L, HttpsFallback.DEFAULT_PROBE_TIMEOUT_MS)
        val effectiveRungTimeout = rungTimeoutMillis.coerceIn(1, effectiveTimeout.toInt())

        val negotiated = withTimeoutOrNull(effectiveTimeout) {
            val job = coroutineContext.job
            val handle = job.invokeOnCompletion { cause ->
                if (cause != null) abort()
            }
            try {
                runInterruptible(dispatcher) {
                    try {
                        if (cancelled.get()) return@runInterruptible false
                        val address = when (val decision = scope.check(host)) {
                            is ScopeDecision.Allowed -> decision.address
                            is ScopeDecision.Refused -> return@runInterruptible false
                        }
                        if (cancelled.get()) return@runInterruptible false
                        // Always perform an active handshake (never skip using cached results).
                        val ladder = TlsLadder(
                            scheduler = scheduler,
                            crypto = crypto,
                            rungTimeoutMillis = effectiveRungTimeout,
                            rungCapMillis = effectiveTimeout.toInt(),
                            dialer = guardedDialer,
                        )
                        val conn = ladder.connect(address, port, host)
                        try {
                            if (cancelled.get()) return@runInterruptible false
                            sharedLadder?.remember(address, port, conn.rung)
                            true
                        } finally {
                            conn.socket.closeQuietly()
                        }
                    } catch (_: Exception) {
                        false
                    } finally {
                        activeSocket.getAndSet(null)?.closeQuietly()
                    }
                }
            } finally {
                handle.dispose()
                activeSocket.getAndSet(null)?.closeQuietly()
            }
        }
        // Distinguish outer coroutine cancellation from the internal timeout.
        coroutineContext.ensureActive()
        return negotiated == true
    }

    private companion object {
        val threadId = AtomicInteger(1)
        val defaultScheduler: ScheduledExecutorService by lazy {
            ScheduledThreadPoolExecutor(
                1,
                ThreadFactory { r ->
                    Thread(r, "rp-https-probe-${threadId.getAndIncrement()}").apply { isDaemon = true }
                },
            ).apply {
                removeOnCancelPolicy = true
                setKeepAliveTime(5, TimeUnit.SECONDS)
                allowCoreThreadTimeOut(true)
            }
        }
    }
}

/**
 * Per-session state machine for the one-time automatic HTTPS fallback. Pure JVM (no Android
 * dependencies) so [RouterSession] delegates to it and JVM tests can verify the full lifecycle.
 * Main thread only.
 */
internal class HttpsFallbackController(
    private val scope: CoroutineScope,
    private val probe: suspend (host: String) -> Boolean,
    private val logEvent: (String) -> Unit = { code -> RpLog.event(code) },
) {
    private var attempted = false
    private var probeJob: Job? = null
    private var probeToken = 0L
    private var probingUrl: String? = null
    private var suppressedFinishUrl: String? = null

    /** True while an active port-443 TLS probe is in flight. */
    val isProbing: Boolean get() = probeJob?.isActive == true

    /**
     * Whether `onPageFinished(url)` belongs to the failed HTTP error page that is being probed or
     * handed off to the HTTPS load, and must therefore not reveal the page or mark it loaded.
     */
    fun shouldSuppressFinish(url: String): Boolean {
        if (isProbing) return true
        val suppressed = suppressedFinishUrl ?: return false
        return url == suppressed || url.startsWith("chrome-error:", ignoreCase = true)
    }

    /** Clears finish suppression once the replacement navigation starts. */
    fun onNavigationStarted(url: String) {
        if (isProbing) return
        val suppressed = suppressedFinishUrl ?: return
        if (url != suppressed && !url.startsWith("chrome-error:", ignoreCase = true)) {
            suppressedFinishUrl = null
        }
    }

    /**
     * Handles a main-frame error. Returns `true` when intercepted by an in-flight or newly started
     * fallback probe (the caller must keep `pageError == null` and defer showing the error);
     * returns `false` when the caller should show the error immediately.
     */
    fun onMainFrameError(
        url: String,
        method: String?,
        error: RouterError,
        onFallbackReady: (httpsUrl: String) -> Unit,
        onFallbackFailed: () -> Unit,
    ): Boolean {
        if (isProbing && url == probingUrl) return true
        if (isProbing) cancelProbe()

        val candidate = HttpsFallback.candidate(url, method, error, attempted) ?: return false

        attempted = true
        probingUrl = url
        suppressedFinishUrl = url
        logEvent(HttpsFallback.EVENT_TRIED)

        val myToken = ++probeToken
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val ok = try {
                probe(candidate.host)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (probeToken != myToken) return@launch
            probeJob = null
            probingUrl = null
            if (ok) {
                logEvent(HttpsFallback.EVENT_OK)
                onFallbackReady(candidate.httpsUrl)
            } else {
                suppressedFinishUrl = null
                logEvent(HttpsFallback.EVENT_SKIPPED)
                onFallbackFailed()
            }
        }
        probeJob = job
        job.start()
        return true
    }

    /** Cancels any in-flight probe without resetting the one-attempt flag. */
    fun cancelProbe() {
        probeToken++
        val job = probeJob
        probeJob = null
        probingUrl = null
        suppressedFinishUrl = null
        job?.cancel()
    }

    /** Cancels any in-flight probe and resets the one-attempt flag for a fresh open. */
    fun reset() {
        cancelProbe()
        attempted = false
    }
}
