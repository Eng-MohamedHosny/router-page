package io.github.engmohamedhosny.routerpage.downloads

import io.github.engmohamedhosny.routerpage.proxy.Authority
import io.github.engmohamedhosny.routerpage.proxy.BodyFraming
import io.github.engmohamedhosny.routerpage.proxy.DialException
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.FramingException
import io.github.engmohamedhosny.routerpage.proxy.Header
import io.github.engmohamedhosny.routerpage.proxy.HttpFraming
import io.github.engmohamedhosny.routerpage.proxy.HttpHead
import io.github.engmohamedhosny.routerpage.proxy.LadderException
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import io.github.engmohamedhosny.routerpage.proxy.ProxyTimeouts
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.ScopeDecision
import io.github.engmohamedhosny.routerpage.proxy.TlsCryptos
import io.github.engmohamedhosny.routerpage.proxy.TlsLadder
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import io.github.engmohamedhosny.routerpage.proxy.normalizeHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.bouncycastle.tls.crypto.TlsCrypto
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/** Metadata from WebView's `DownloadListener` plus the origin's cookies from `CookieManager`. */
data class DownloadRequest(
    val url: String,
    val userAgent: String? = null,
    val contentDisposition: String? = null,
    val mimeType: String? = null,
    val contentLength: Long = -1L,
    /** Cookie header for [url]'s origin (caller supplies `CookieManager.getInstance().getCookie(url)`). */
    val cookie: String? = null,
    /** Optional same-origin Referer header if known. */
    val referer: String? = null,
)

data class DownloadProgress(
    val bytesWritten: Long,
    /** Total expected bytes if known from response or request `Content-Length`, else `null`. */
    val totalBytes: Long?,
)

data class ParsedDownloadUrl(
    val scheme: String,
    val host: String,
    val port: Int,
    val originForm: String,
) {
    val isHttps: Boolean get() = scheme == "https"

    fun hostHeader(): String {
        val bracketed = if (':' in host) "[$host]" else host
        val defaultPort = if (isHttps) 443 else 80
        return if (port == defaultPort) bracketed else "$bracketed:$port"
    }
}

sealed interface DownloadResult {
    data class Success(
        val statusCode: Int,
        val bytesWritten: Long,
        val contentLength: Long?,
        val contentType: String?,
        val contentDisposition: String?,
        val suggestedFilename: String,
    ) : DownloadResult

    /** Redirect (3xx). Never followed automatically: the caller decides how to present or handle it. */
    data class Redirect(
        val statusCode: Int,
        val location: String?,
    ) : DownloadResult

    /** Non-2xx, non-3xx HTTP response (e.g., 401, 403, 404, 500). */
    data class HttpError(
        val statusCode: Int,
        val reasonPhrase: String,
    ) : DownloadResult

    /** Refused by [Scope] or failed in network/TLS/framing. */
    data class Failed(
        val error: ProxyError,
        val detail: String,
    ) : DownloadResult

    /** Response declared or streamed more than [maxBytes] (default 64 MB). */
    data class SizeLimitExceeded(
        val maxBytes: Long,
        val bytesReceived: Long,
        val declaredContentLength: Long? = null,
    ) : DownloadResult

    /** Failed while writing to the caller-provided [OutputStream] (e.g. SAF storage error). */
    data class StorageError(
        val detail: String,
    ) : DownloadResult

    /** Cancelled via [DownloadCancellation.cancel]. */
    data class Cancelled(
        val bytesWritten: Long,
    ) : DownloadResult

    /** URL is malformed or uses a non-http(s) scheme. */
    data class InvalidUrl(
        val detail: String,
    ) : DownloadResult
}

/**
 * Cancellation token for an active [RouterDownloader.download] call. Calling [cancel] immediately
 * closes any active TCP socket so a blocked connect, TLS handshake, or body read aborts at once.
 */
class DownloadCancellation {
    private val cancelled = AtomicBoolean(false)
    private val activeSocket = AtomicReference<Socket?>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    val isCancelled: Boolean get() = cancelled.get()

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) {
            activeSocket.getAndSet(null)?.closeQuietly()
            listeners.forEach { runCatching { it() } }
        }
    }

    internal fun attachSocket(socket: Socket) {
        activeSocket.set(socket)
        if (cancelled.get()) {
            activeSocket.getAndSet(null)?.closeQuietly()
        }
    }

    internal fun clearSocket() {
        activeSocket.set(null)
    }

    internal fun addListener(listener: () -> Unit): () -> Unit {
        listeners += listener
        if (cancelled.get()) runCatching { listener() }
        return { listeners -= listener }
    }
}

/**
 * Fetches GET downloads triggered by WebView's `DownloadListener` through the app's own LAN path:
 * [Scope] -> [Dialer] (`net.LanDialer`) -> [TlsLadder] / `LegacyTlsClient`, streaming the decoded
 * response body straight into a caller-supplied [OutputStream] (SAF).
 *
 * Never uses Android's `DownloadManager`, which bypasses the in-app proxy, LAN binding, and legacy
 * TLS ladder (plan §5).
 *
 * Rules enforced:
 * - Same private-LAN [Scope] rules as the proxy; dials only the validated IP.
 * - Never follows HTTP redirects (reports [DownloadResult.Redirect]).
 * - Streams to [OutputStream] without buffering the file in RAM; capped at [maxBytes] (64 MB).
 * - Immediate cancellation via [DownloadCancellation] or coroutine cancellation.
 */
class RouterDownloader(
    private val scope: Scope,
    private val dialer: Dialer,
    /** Optional `ProxyServer.ladder` so warm TLS rung cache entries are shared both ways. */
    private val sharedLadder: TlsLadder? = null,
    private val crypto: () -> TlsCrypto = { TlsCryptos.upstream },
    private val timeouts: ProxyTimeouts = ProxyTimeouts(),
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    scheduler: ScheduledExecutorService? = null,
) : Closeable {

    private val ownsScheduler = scheduler == null
    private val timerScheduler: ScheduledExecutorService = scheduler ?: ScheduledThreadPoolExecutor(1, daemonThreads("rp-dl-timer")).apply {
        removeOnCancelPolicy = true
    }

    /**
     * Streams a GET download for [request] into [output].
     *
     * Cancelling [cancellation] closes the active socket immediately and returns
     * [DownloadResult.Cancelled]. Cancelling the calling coroutine also closes the active socket
     * immediately and rethrows [CancellationException].
     */
    suspend fun download(
        request: DownloadRequest,
        output: OutputStream,
        onProgress: (DownloadProgress) -> Unit = {},
        cancellation: DownloadCancellation = DownloadCancellation(),
    ): DownloadResult {
        val parsed = parseUrl(request.url)
            ?: return DownloadResult.InvalidUrl("only http:// and https:// URLs can be downloaded")
        if (cancellation.isCancelled) return DownloadResult.Cancelled(0L)

        val parentJob = coroutineContext.job
        val coroutineCancelled = AtomicBoolean(false)
        val result = coroutineScope {
            val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    if (!parentJob.isActive) {
                        coroutineCancelled.set(true)
                        cancellation.cancel()
                    }
                }
            }
            try {
                runInterruptible(dispatcher) {
                    downloadBlocking(parsed, request, output, onProgress, cancellation)
                }
            } finally {
                cancelWatcher.cancel()
            }
        }
        if (coroutineCancelled.get()) throw CancellationException("download cancelled")
        return result
    }

    private fun downloadBlocking(
        parsed: ParsedDownloadUrl,
        request: DownloadRequest,
        output: OutputStream,
        onProgress: (DownloadProgress) -> Unit,
        cancellation: DownloadCancellation,
    ): DownloadResult {
        if (cancellation.isCancelled) return DownloadResult.Cancelled(0L)

        val address = when (val decision = scope.check(parsed.host)) {
            is ScopeDecision.Allowed -> decision.address
            is ScopeDecision.Refused -> return DownloadResult.Failed(decision.error, decision.reason)
        }
        if (cancellation.isCancelled) return DownloadResult.Cancelled(0L)

        var activeSocket: Socket? = null
        var bytesWritten = 0L
        try {
            val streamPair = openUpstream(parsed, address, cancellation)
            activeSocket = streamPair.socket
            cancellation.attachSocket(activeSocket)
            if (cancellation.isCancelled) return DownloadResult.Cancelled(0L)

            sendGetRequest(parsed, request, streamPair.output)

            val input = BufferedInputStream(streamPair.input, BUFFER_BYTES)
            val (status, head) = readFinalResponseHead(input)

            if (status.code == 407) {
                return DownloadResult.Failed(ProxyError.BAD_RESPONSE, "router asked for proxy authentication")
            }
            if (status.code in 300..399) {
                return DownloadResult.Redirect(status.code, head.first("Location"))
            }
            if (status.code !in 200..299) {
                return DownloadResult.HttpError(status.code, status.reasonPhrase)
            }

            val framing = HttpFraming.responseFraming("GET", status.code, head)
            val declaredLength = (framing as? BodyFraming.Length)?.bytes
            if (declaredLength != null && declaredLength > maxBytes) {
                return DownloadResult.SizeLimitExceeded(
                    maxBytes = maxBytes,
                    bytesReceived = 0L,
                    declaredContentLength = declaredLength,
                )
            }

            val totalForProgress = declaredLength ?: request.contentLength.takeIf { it > 0L }
            val responseContentType = head.first("Content-Type")
            val responseDisposition = head.first("Content-Disposition")
            val suggestedFilename = FilenameResolver.resolve(
                contentDisposition = responseDisposition ?: request.contentDisposition,
                url = request.url,
                mimeType = responseContentType ?: request.mimeType,
            )

            val streamOutcome = streamBody(
                framing = framing,
                input = input,
                output = output,
                totalForProgress = totalForProgress,
                onProgress = onProgress,
                cancellation = cancellation,
                onBytesWritten = { bytesWritten = it },
            )
            return when (streamOutcome) {
                is StreamOutcome.Done -> {
                    writeGuarded { output.flush() }
                    DownloadResult.Success(
                        statusCode = status.code,
                        bytesWritten = streamOutcome.bytesWritten,
                        contentLength = declaredLength,
                        contentType = responseContentType,
                        contentDisposition = responseDisposition,
                        suggestedFilename = suggestedFilename,
                    )
                }
                is StreamOutcome.LimitExceeded -> DownloadResult.SizeLimitExceeded(
                    maxBytes = maxBytes,
                    bytesReceived = streamOutcome.bytesReceived,
                    declaredContentLength = declaredLength,
                )
                is StreamOutcome.Cancelled -> DownloadResult.Cancelled(streamOutcome.bytesWritten)
            }
        } catch (e: StorageWriteException) {
            return DownloadResult.StorageError(e.cause?.message ?: e.message ?: "storage write failed")
        } catch (e: DownloadCancelledException) {
            return DownloadResult.Cancelled(bytesWritten)
        } catch (e: LadderException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(e.error, e.message ?: e.error.message)
        } catch (e: DialException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(e.error, e.message ?: e.error.message)
        } catch (e: FramingException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(ProxyError.BAD_RESPONSE, e.message ?: "bad response framing")
        } catch (e: BadResponseException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(ProxyError.BAD_RESPONSE, e.message ?: "bad response")
        } catch (e: SocketTimeoutException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(ProxyError.TIMEOUT, e.message ?: "timed out")
        } catch (e: SocketException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(ProxyError.UNREACHABLE, e.message ?: "connection lost")
        } catch (e: IOException) {
            if (cancellation.isCancelled) return DownloadResult.Cancelled(bytesWritten)
            return DownloadResult.Failed(ProxyError.UNREACHABLE, e.message ?: "I/O error")
        } finally {
            cancellation.clearSocket()
            // Abort by closing the underlying socket (plan §16.1), never protocol.close() from another thread.
            activeSocket?.closeQuietly()
        }
    }

    private data class UpstreamStreams(
        val socket: Socket,
        val input: InputStream,
        val output: OutputStream,
    )

    private fun openUpstream(
        parsed: ParsedDownloadUrl,
        address: InetAddress,
        cancellation: DownloadCancellation,
    ): UpstreamStreams {
        val guardedDialer = CancellableDialer(dialer, cancellation)
        if (parsed.isHttps) {
            val localLadder = TlsLadder(
                scheduler = timerScheduler,
                crypto = crypto,
                rungTimeoutMillis = timeouts.rungMillis,
                dialer = guardedDialer,
            )
            sharedLadder?.cachedRung(address, parsed.port)?.let { cached ->
                localLadder.remember(address, parsed.port, cached)
            }
            val conn = localLadder.connect(address, parsed.port, parsed.host)
            sharedLadder?.remember(address, parsed.port, conn.rung)
            conn.socket.soTimeout = timeouts.readMillis
            return UpstreamStreams(conn.socket, conn.protocol.inputStream, conn.protocol.outputStream)
        } else {
            val socket = guardedDialer.connect(address, parsed.port, timeouts.connectMillis)
            socket.tcpNoDelay = true
            socket.soTimeout = timeouts.readMillis
            return UpstreamStreams(socket, socket.getInputStream(), socket.getOutputStream())
        }
    }

    private fun sendGetRequest(
        parsed: ParsedDownloadUrl,
        request: DownloadRequest,
        output: OutputStream,
    ) {
        val headers = ArrayList<Header>(7)
        headers += Header("Host", parsed.hostHeader())
        headers += Header("User-Agent", sanitizeHeaderValue(request.userAgent) ?: DEFAULT_USER_AGENT)
        headers += Header("Accept", "*/*")
        headers += Header("Accept-Encoding", "identity")
        sanitizeHeaderValue(request.cookie)?.let { headers += Header("Cookie", it) }
        sanitizeHeaderValue(request.referer)?.let { headers += Header("Referer", it) }
        headers += Header("Connection", "close")

        HttpHead.write(output, "GET ${parsed.originForm} HTTP/1.1", headers)
        output.flush()
    }

    private fun readFinalResponseHead(input: InputStream): Pair<io.github.engmohamedhosny.routerpage.proxy.StatusLine, HttpHead> {
        var interim = 0
        while (true) {
            val head = HttpHead.read(input) ?: throw BadResponseException("closed without a response")
            val line = HttpFraming.parseStatusLine(head.startLine)
                ?: throw BadResponseException("bad status line")
            if (line.code !in 100..199) return line to head
            if (line.code == 101 || ++interim > MAX_INTERIM) {
                throw BadResponseException("unexpected ${line.code}")
            }
        }
    }

    private sealed interface StreamOutcome {
        data class Done(val bytesWritten: Long) : StreamOutcome
        data class LimitExceeded(val bytesReceived: Long) : StreamOutcome
        data class Cancelled(val bytesWritten: Long) : StreamOutcome
    }

    private fun streamBody(
        framing: BodyFraming,
        input: InputStream,
        output: OutputStream,
        totalForProgress: Long?,
        onProgress: (DownloadProgress) -> Unit,
        cancellation: DownloadCancellation,
        onBytesWritten: (Long) -> Unit,
    ): StreamOutcome {
        var written = 0L
        val buffer = ByteArray(BUFFER_BYTES)

        fun reportWrite(count: Int) {
            written += count
            onBytesWritten(written)
            onProgress(DownloadProgress(written, totalForProgress))
        }

        fun streamExact(expected: Long): StreamOutcome? {
            var remaining = expected
            while (remaining > 0L) {
                if (cancellation.isCancelled) return StreamOutcome.Cancelled(written)
                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                val n = input.read(buffer, 0, toRead)
                if (n < 0) throw FramingException("truncated body: $remaining of $expected bytes missing")
                if (n == 0) continue
                if (written + n > maxBytes) {
                    return StreamOutcome.LimitExceeded(written + n)
                }
                writeGuarded { output.write(buffer, 0, n) }
                remaining -= n
                reportWrite(n)
            }
            return null
        }

        return when (framing) {
            BodyFraming.None -> StreamOutcome.Done(0L)
            is BodyFraming.Length -> {
                streamExact(framing.bytes)?.let { return it }
                StreamOutcome.Done(written)
            }
            BodyFraming.Chunked -> {
                while (true) {
                    if (cancellation.isCancelled) return StreamOutcome.Cancelled(written)
                    val sizeLine = readLine(input)
                    val digits = sizeLine.substringBefore(';').trim()
                    val size = digits.takeIf { it.isNotEmpty() && it.all(::isHex) }?.toLongOrNull(16)
                        ?: throw FramingException("bad chunk size")
                    if (size == 0L) break
                    if (size > maxBytes - written) {
                        val reported = if (size > Long.MAX_VALUE - written) Long.MAX_VALUE else written + size
                        return StreamOutcome.LimitExceeded(reported)
                    }
                    streamExact(size)?.let { return it }
                    if (readLine(input).isNotEmpty()) throw FramingException("chunk longer than announced")
                }
                // Consume optional trailers until the terminating empty line.
                var trailerBytes = 0
                while (true) {
                    val trailer = readLine(input)
                    if (trailer.isEmpty()) break
                    trailerBytes += trailer.length
                    if (trailerBytes > MAX_TRAILER_BYTES) throw FramingException("trailers too large")
                }
                StreamOutcome.Done(written)
            }
            BodyFraming.UntilClose -> {
                while (true) {
                    if (cancellation.isCancelled) return StreamOutcome.Cancelled(written)
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n == 0) continue
                    if (written + n > maxBytes) {
                        return StreamOutcome.LimitExceeded(written + n)
                    }
                    writeGuarded { output.write(buffer, 0, n) }
                    reportWrite(n)
                }
                StreamOutcome.Done(written)
            }
        }
    }

    private fun readLine(input: InputStream): String {
        val line = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) throw FramingException("truncated chunked body")
            if (b == '\n'.code) break
            line.write(b)
            if (line.size() > MAX_LINE_BYTES) throw FramingException("chunk line too long")
        }
        return String(line.toByteArray(), Charsets.ISO_8859_1).removeSuffix("\r")
    }

    private inline fun writeGuarded(action: () -> Unit) {
        try {
            action()
        } catch (e: IOException) {
            throw StorageWriteException(e)
        }
    }

    private fun sanitizeHeaderValue(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val cleaned = value.replace('\r', ' ').replace('\n', ' ').replace('\u0000', ' ').trim()
        return cleaned.ifEmpty { null }
    }

    private fun isHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    override fun close() {
        if (ownsScheduler) timerScheduler.shutdownNow()
    }

    private class BadResponseException(message: String) : IOException(message)
    private class StorageWriteException(cause: IOException) : IOException(cause)
    private class DownloadCancelledException : IOException("download cancelled")

    /** Wraps [delegate] so cancellation aborts in-flight connects and blocks further ladder rungs. */
    private class CancellableDialer(
        private val delegate: Dialer,
        private val cancellation: DownloadCancellation,
    ) : Dialer {
        override fun connect(
            address: InetAddress,
            port: Int,
            timeoutMillis: Int,
            onSocket: (Socket) -> Unit,
        ): Socket {
            if (cancellation.isCancelled) throw DownloadCancelledException()
            val socket = delegate.connect(address, port, timeoutMillis) { raw ->
                cancellation.attachSocket(raw)
                onSocket(raw)
                if (cancellation.isCancelled) raw.closeQuietly()
            }
            cancellation.attachSocket(socket)
            if (cancellation.isCancelled) {
                socket.closeQuietly()
                throw DownloadCancelledException()
            }
            return socket
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 64L * 1024L * 1024L
        private const val BUFFER_BYTES = 64 * 1024
        private const val MAX_INTERIM = 8
        private const val MAX_LINE_BYTES = 8192
        private const val MAX_TRAILER_BYTES = 32 * 1024
        private const val DEFAULT_USER_AGENT = "RouterPage"

        /**
         * Parses an http(s) URL without `java.net.URI`, so router CGI query characters such as `|`,
         * `{`, `}`, and `_` survive intact (same rule as `HttpFraming.parseTarget`). Rejects
         * non-http(s) schemes and CR/LF/NUL injection characters.
         */
        fun parseUrl(url: String): ParsedDownloadUrl? {
            val trimmed = url.trim()
            if (trimmed.isEmpty() || trimmed.any { it == '\r' || it == '\n' || it == '\u0000' }) return null

            val scheme: String
            val rest: String
            when {
                trimmed.startsWith("https://", ignoreCase = true) -> {
                    scheme = "https"
                    rest = trimmed.substring("https://".length)
                }
                trimmed.startsWith("http://", ignoreCase = true) -> {
                    scheme = "http"
                    rest = trimmed.substring("http://".length)
                }
                else -> return null
            }

            val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
            val defaultPort = if (scheme == "https") 443 else 80
            val authority = Authority.parse(rest.substring(0, end).substringAfterLast('@'), defaultPort) ?: return null
            val host = normalizeHost(authority.host)
            if (host.isEmpty()) return null

            val tail = rest.substring(end).substringBefore('#')
            val originForm = when {
                tail.isEmpty() -> "/"
                tail.startsWith("/") -> tail
                else -> "/$tail"
            }
            return ParsedDownloadUrl(scheme, host, authority.port, originForm)
        }

        private fun daemonThreads(name: String): ThreadFactory {
            val count = AtomicInteger()
            return ThreadFactory { task ->
                Thread(task, "$name-${count.incrementAndGet()}").apply { isDaemon = true }
            }
        }
    }
}
