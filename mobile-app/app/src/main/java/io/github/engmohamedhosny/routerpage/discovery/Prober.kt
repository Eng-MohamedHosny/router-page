package io.github.engmohamedhosny.routerpage.discovery

import io.github.engmohamedhosny.routerpage.proxy.AddressClass
import io.github.engmohamedhosny.routerpage.proxy.Authority
import io.github.engmohamedhosny.routerpage.proxy.DialException
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import io.github.engmohamedhosny.routerpage.proxy.LegacyTlsClient
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import io.github.engmohamedhosny.routerpage.proxy.Rung
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.ScopeDecision
import io.github.engmohamedhosny.routerpage.proxy.TlsCryptos
import io.github.engmohamedhosny.routerpage.proxy.cipherSuiteName
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import io.github.engmohamedhosny.routerpage.proxy.isIpLiteral
import io.github.engmohamedhosny.routerpage.proxy.normalizeHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.tls.TlsClientProtocol
import org.bouncycastle.tls.crypto.TlsCrypto
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/**
 * Probes candidate LAN addresses over bound sockets (via [Dialer], in production
 * `net.LanDialer`) to find routers and inspect their TLS/HTTP identity (plan §4).
 *
 * Rules enforced here:
 * - Private LAN addresses only (loopback only when [allowLoopback] is set in tests).
 * - Never falls back to the system default network for sockets or DNS.
 * - Strictly read-only: a single `GET /` (≤ 16 KB, never POST, never credentials) and a single
 *   rung-1 legacy TLS handshake (no retries).
 * - Concurrency bounded by [ProbeOptions.maxConcurrentSockets] (default 8 sockets).
 * - Instant cancellation: cancelling the collector closes every active socket immediately.
 */
class Prober(
    private val dialer: Dialer,
    private val resolver: HostResolver = (dialer as? HostResolver)
        ?: HostResolver { throw UnknownHostException(it) },
    private val crypto: () -> TlsCrypto = { TlsCryptos.upstream },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val wallClockMillis: () -> Long = System::currentTimeMillis,
    private val allowLoopback: Boolean = false,
    private val portsFor: ((InetAddress, Boolean) -> List<ProbePort>)? = null,
) {
    private val scope = Scope(resolver = resolver, allowLoopback = allowLoopback)

    /**
     * Full discovery pipeline: inspects [gateways], emits [DiscoveryEvent.State], then probes all
     * generated candidates concurrently and streams [DiscoveryEvent.Found] (and at most one
     * [DiscoveryEvent.VpnLockdown] if socket binding is refused by a VPN lockdown).
     */
    fun discover(
        gateways: Gateways,
        options: ProbeOptions = ProbeOptions(),
    ): Flow<DiscoveryEvent> = channelFlow {
        val state = gateways.inspect()
        send(DiscoveryEvent.State(state))
        if (state !is NetworkState.Ready) return@channelFlow

        val candidates = Gateways.candidatesFor(state).filter(::isAllowedAddress).distinct()
        if (candidates.isEmpty()) return@channelFlow

        val semaphore = Semaphore(options.maxConcurrentSockets.coerceAtLeast(1))
        val lockdownReported = AtomicBoolean(false)

        for (address in candidates) {
            launch {
                when (val outcome = probeHost(address, options, semaphore)) {
                    is HostProbeOutcome.Found -> send(DiscoveryEvent.Found(outcome.result))
                    is HostProbeOutcome.VpnLockdown -> {
                        if (lockdownReported.compareAndSet(false, true)) {
                            send(DiscoveryEvent.VpnLockdown(outcome.detail))
                        }
                    }
                    HostProbeOutcome.NoAnswer -> Unit
                }
            }
        }
    }

    /**
     * Probes [candidates] concurrently with bounded socket concurrency and streams each answering
     * [DiscoveryResult] as soon as its probes complete. Cancel the collecting coroutine to abort
     * immediately.
     */
    fun probe(
        candidates: List<InetAddress>,
        options: ProbeOptions = ProbeOptions(),
    ): Flow<DiscoveryResult> = channelFlow {
        val filtered = candidates.filter(::isAllowedAddress).distinct()
        if (filtered.isEmpty()) return@channelFlow

        val semaphore = Semaphore(options.maxConcurrentSockets.coerceAtLeast(1))
        for (address in filtered) {
            launch {
                val outcome = probeHost(address, options, semaphore)
                if (outcome is HostProbeOutcome.Found) {
                    send(outcome.result)
                }
            }
        }
    }

    /** Callback-style convenience wrapper around [probe]. */
    suspend fun probe(
        candidates: List<InetAddress>,
        options: ProbeOptions = ProbeOptions(),
        onResult: (DiscoveryResult) -> Unit,
    ) {
        probe(candidates, options).collect { onResult(it) }
    }

    /**
     * "Check connection" for one saved router address (IP literal, `host:port`, `http(s)://host`,
     * or LAN hostname). Returns [ConnectionCheckResult.Answered] ("answered in N ms") or
     * [ConnectionCheckResult.NotAnswering].
     */
    suspend fun checkConnection(
        savedAddress: String,
        timeoutMillis: Int = ProbeOptions.DEFAULT_CONNECT_TIMEOUT_MS,
        includeAlternatePorts: Boolean = false,
        graceMillis: Long = CHECK_GRACE_MILLIS,
    ): ConnectionCheckResult {
        val parsed = parseSavedAddress(savedAddress)
            ?: return ConnectionCheckResult.NotAnswering(UnreachableReason.INVALID_ADDRESS, "invalid address")

        val decision = runInterruptible(dispatcher) { scope.check(parsed.host) }
        val resolved = when (decision) {
            is ScopeDecision.Allowed -> decision.address
            is ScopeDecision.Refused -> return ConnectionCheckResult.NotAnswering(
                reason = mapProxyError(decision.error),
                detail = decision.reason,
            )
        }

        val ports = when {
            parsed.explicitPort != null -> listOf(
                ProbePort(
                    port = parsed.explicitPort,
                    isHttps = parsed.explicitScheme == RouterScheme.HTTPS || parsed.explicitPort in HTTPS_PORTS,
                ),
            )
            parsed.explicitScheme == RouterScheme.HTTPS -> listOf(ProbePort(443, isHttps = true))
            parsed.explicitScheme == RouterScheme.HTTP -> listOf(ProbePort(80, isHttps = false))
            else -> resolvePorts(resolved, includeAlternatePorts)
        }

        return checkAddress(resolved, ports, timeoutMillis, graceMillis)
    }

    /** Direct [InetAddress] overload for "Check connection". */
    suspend fun checkConnection(
        address: InetAddress,
        ports: List<ProbePort>? = null,
        timeoutMillis: Int = ProbeOptions.DEFAULT_CONNECT_TIMEOUT_MS,
        includeAlternatePorts: Boolean = false,
        graceMillis: Long = CHECK_GRACE_MILLIS,
    ): ConnectionCheckResult {
        if (!isAllowedAddress(address)) {
            return ConnectionCheckResult.NotAnswering(UnreachableReason.OUT_OF_SCOPE, "address is not private")
        }
        val targetPorts = ports ?: resolvePorts(address, includeAlternatePorts)
        return checkAddress(address, targetPorts, timeoutMillis, graceMillis)
    }

    private suspend fun checkAddress(
        address: InetAddress,
        ports: List<ProbePort>,
        timeoutMillis: Int,
        graceMillis: Long,
    ): ConnectionCheckResult {
        if (ports.isEmpty()) {
            return ConnectionCheckResult.NotAnswering(UnreachableReason.INVALID_ADDRESS, "no ports to check")
        }
        val semaphore = Semaphore(ports.size.coerceIn(1, ProbeOptions.DEFAULT_MAX_CONCURRENCY))

        val outcomes = coroutineScope {
            val channel = Channel<TcpCheckOutcome>(ports.size)
            val jobs = ports.map { spec ->
                launch {
                    val outcome = tcpProbeOnly(address, spec, timeoutMillis, semaphore)
                    channel.trySend(outcome)
                }
            }

            val collected = ArrayList<TcpCheckOutcome>(ports.size)
            var graceJob: kotlinx.coroutines.Job? = null
            try {
                while (collected.size < ports.size) {
                    val item = channel.receiveCatching().getOrNull() ?: break
                    collected += item
                    if (item is TcpCheckOutcome.Open && graceJob == null && collected.size < ports.size) {
                        // Once one port answers, give sibling ports a brief grace window so a
                        // silently dropped port (e.g. :443 on an HTTP-only router) does not stall.
                        graceJob = launch {
                            delay(graceMillis)
                            channel.close()
                        }
                    }
                }
            } finally {
                graceJob?.cancel()
                jobs.forEach { it.cancel() }
            }
            collected
        }

        val open = outcomes.filterIsInstance<TcpCheckOutcome.Open>()
        if (open.isNotEmpty()) {
            val orderedOpen = ports.mapNotNull { spec -> open.firstOrNull { it.spec.port == spec.port } }
            val preferred = orderedOpen.firstOrNull { it.spec.isHttps } ?: orderedOpen.first()
            return ConnectionCheckResult.Answered(
                address = address,
                roundTripMillis = orderedOpen.minOf { it.rttMillis },
                openPorts = orderedOpen.map { it.spec.port },
                preferredScheme = if (preferred.spec.isHttps) RouterScheme.HTTPS else RouterScheme.HTTP,
                preferredPort = preferred.spec.port,
            )
        }

        val failures = outcomes.filterIsInstance<TcpCheckOutcome.Failed>()
        val reason = when {
            failures.any { it.reason == UnreachableReason.VPN_LOCKDOWN } -> UnreachableReason.VPN_LOCKDOWN
            failures.any { it.reason == UnreachableReason.NO_LAN_NETWORK } -> UnreachableReason.NO_LAN_NETWORK
            failures.isNotEmpty() && failures.all { it.reason == UnreachableReason.REFUSED } -> UnreachableReason.REFUSED
            failures.any { it.reason == UnreachableReason.TIMEOUT } -> UnreachableReason.TIMEOUT
            else -> UnreachableReason.UNREACHABLE
        }
        val detail = failures.firstOrNull { it.reason == reason }?.detail
        return ConnectionCheckResult.NotAnswering(reason, detail)
    }

    private suspend fun probeHost(
        address: InetAddress,
        options: ProbeOptions,
        semaphore: Semaphore,
    ): HostProbeOutcome {
        val ports = resolvePorts(address, options.includeAlternatePorts)
        if (ports.isEmpty()) return HostProbeOutcome.NoAnswer

        val portOutcomes = coroutineScope {
            ports.map { spec ->
                async { probePort(address, spec, options, semaphore) }
            }.map { it.await() }
        }

        val open = portOutcomes.filterIsInstance<PortProbeOutcome.Open>()
        if (open.isEmpty()) {
            val lockdown = portOutcomes.filterIsInstance<PortProbeOutcome.VpnLockdown>().firstOrNull()
            return if (lockdown != null) HostProbeOutcome.VpnLockdown(lockdown.detail) else HostProbeOutcome.NoAnswer
        }

        val bestHttps = open.firstOrNull { it.spec.isHttps && it.tls != null }
        val bestHttp = open.firstOrNull { !it.spec.isHttps && it.page != null }
            ?: open.firstOrNull { !it.spec.isHttps }

        val preferredScheme: RouterScheme
        val preferredPort: Int
        when {
            bestHttps != null -> {
                preferredScheme = RouterScheme.HTTPS
                preferredPort = bestHttps.spec.port
            }
            bestHttp != null -> {
                preferredScheme = RouterScheme.HTTP
                preferredPort = bestHttp.spec.port
            }
            else -> {
                preferredScheme = RouterScheme.HTTPS
                preferredPort = open.first().spec.port
            }
        }

        val tls = bestHttps?.tls
        val title = pickBestTitle(bestHttps?.page?.title, bestHttp?.page?.title)
        val server = bestHttps?.page?.server ?: bestHttp?.page?.server
        val authRealm = bestHttps?.page?.authRealm ?: bestHttp?.page?.authRealm
        val modelGuess = PageParser.guessModel(
            title = title,
            server = server,
            certSubject = tls?.cert?.subject,
            authRealm = authRealm,
        )

        return HostProbeOutcome.Found(
            DiscoveryResult(
                address = address,
                openPorts = open.map { it.spec.port },
                preferredScheme = preferredScheme,
                preferredPort = preferredPort,
                tls = tls,
                title = title,
                serverHeader = server,
                modelGuess = modelGuess,
                roundTripMillis = open.minOf { it.rttMillis },
            ),
        )
    }

    private suspend fun probePort(
        address: InetAddress,
        spec: ProbePort,
        options: ProbeOptions,
        semaphore: Semaphore,
    ): PortProbeOutcome = semaphore.withPermit {
        val activeSocket = AtomicReference<Socket?>()
        try {
            val started = clockMillis()
            val socket = try {
                connectWithTimeout(address, spec.port, options.connectTimeoutMillis, activeSocket)
            } catch (e: DialException) {
                return@withPermit if (e.error == ProxyError.VPN_LOCKDOWN) {
                    PortProbeOutcome.VpnLockdown(e.message)
                } else {
                    PortProbeOutcome.Closed
                }
            } catch (e: IOException) {
                return@withPermit PortProbeOutcome.Closed
            } ?: return@withPermit PortProbeOutcome.Closed

            val rttMillis = maxOf(1L, clockMillis() - started)

            if (spec.isHttps) {
                var tlsSummary: TlsSummary? = null
                var page: ParsedHttpPage? = null
                withSocketTimeout(socket, options.readTimeoutMillis) {
                    socket.tcpNoDelay = true
                    socket.soTimeout = options.readTimeoutMillis
                    // IP literals are never sent as SNI (plan §3.4).
                    val sni = address.hostAddress?.let(::normalizeHost)?.takeUnless(::isIpLiteral)
                    val client = LegacyTlsClient(crypto(), Rung.ONE, sni)
                    val protocol = TlsClientProtocol(socket.getInputStream(), socket.getOutputStream())
                    protocol.connect(client)
                    tlsSummary = TlsSummary(
                        version = client.negotiatedVersion?.name ?: "unknown",
                        cipherSuite = cipherSuiteName(client.negotiatedCipherSuite),
                        secureRenegotiation = client.secureRenegotiation == true,
                        cert = client.serverCertificateDer?.let { CertParser.parse(it, wallClockMillis()) },
                    )
                    // Best-effort GET / on the already-negotiated TLS session (max 16 KB).
                    page = runCatching {
                        fetchRootPage(
                            input = protocol.inputStream,
                            output = protocol.outputStream,
                            hostHeader = Gateways.formatHostHeader(address, spec.port, isHttps = true),
                            maxBytes = options.maxResponseBytes,
                        )
                    }.getOrNull()
                }
                PortProbeOutcome.Open(spec = spec, rttMillis = rttMillis, tls = tlsSummary, page = page)
            } else {
                var page: ParsedHttpPage? = null
                withSocketTimeout(socket, options.readTimeoutMillis) {
                    socket.tcpNoDelay = true
                    socket.soTimeout = options.readTimeoutMillis
                    page = runCatching {
                        fetchRootPage(
                            input = socket.getInputStream(),
                            output = socket.getOutputStream(),
                            hostHeader = Gateways.formatHostHeader(address, spec.port, isHttps = false),
                            maxBytes = options.maxResponseBytes,
                        )
                    }.getOrNull()
                }
                PortProbeOutcome.Open(spec = spec, rttMillis = rttMillis, tls = null, page = page)
            }
        } finally {
            activeSocket.getAndSet(null)?.closeQuietly()
        }
    }

    private suspend fun tcpProbeOnly(
        address: InetAddress,
        spec: ProbePort,
        timeoutMillis: Int,
        semaphore: Semaphore,
    ): TcpCheckOutcome = semaphore.withPermit {
        val activeSocket = AtomicReference<Socket?>()
        try {
            val started = clockMillis()
            val socket = try {
                connectWithTimeout(address, spec.port, timeoutMillis, activeSocket)
            } catch (e: DialException) {
                return@withPermit TcpCheckOutcome.Failed(classifyDialFailure(e), e.message)
            } catch (e: IOException) {
                return@withPermit TcpCheckOutcome.Failed(classifyIoFailure(e), e.message)
            }
            if (socket == null) {
                TcpCheckOutcome.Failed(UnreachableReason.TIMEOUT, "timed out after $timeoutMillis ms")
            } else {
                TcpCheckOutcome.Open(spec, maxOf(1L, clockMillis() - started))
            }
        } finally {
            activeSocket.getAndSet(null)?.closeQuietly()
        }
    }

    /**
     * Connects through [dialer] within [timeoutMillis]. Registers the socket before `connect()` so
     * either coroutine cancellation or timeout immediately closes the socket and unblocks I/O.
     * Returns `null` on timeout; rethrows [CancellationException] on parent cancellation.
     */
    private suspend fun connectWithTimeout(
        address: InetAddress,
        port: Int,
        timeoutMillis: Int,
        activeSocket: AtomicReference<Socket?>,
    ): Socket? = withTimeoutOrNull(timeoutMillis.toLong()) {
        val job = coroutineContext.job
        val reg = job.invokeOnCompletion { cause ->
            if (cause != null) activeSocket.get()?.closeQuietly()
        }
        try {
            runInterruptible(dispatcher) {
                val connected = dialer.connect(address, port, timeoutMillis) { sock ->
                    activeSocket.set(sock)
                    if (!job.isActive) sock.closeQuietly()
                }
                activeSocket.set(connected)
                if (!job.isActive) {
                    connected.closeQuietly()
                    throw CancellationException("probe cancelled")
                }
                connected
            }
        } finally {
            reg.dispose()
        }
    }

    /** Runs blocking I/O on [socket] bounded by [timeoutMillis], closing [socket] on timeout/cancel. */
    private suspend fun withSocketTimeout(
        socket: Socket,
        timeoutMillis: Int,
        block: () -> Unit,
    ) {
        withTimeoutOrNull(timeoutMillis.toLong()) {
            val job = coroutineContext.job
            val reg = job.invokeOnCompletion { cause ->
                if (cause != null) socket.closeQuietly()
            }
            try {
                runInterruptible(dispatcher) {
                    try {
                        block()
                    } catch (e: IOException) {
                        if (!job.isActive) throw CancellationException("probe cancelled", e)
                        // Handshake / read error on a single non-retried attempt: ignore here.
                    }
                }
            } finally {
                reg.dispose()
            }
        }
    }

    private fun fetchRootPage(
        input: InputStream,
        output: OutputStream,
        hostHeader: String,
        maxBytes: Int,
    ): ParsedHttpPage {
        val request = "GET / HTTP/1.1\r\n" +
            "Host: $hostHeader\r\n" +
            "User-Agent: RouterPage\r\n" +
            "Accept: text/html, */*;q=0.1\r\n" +
            "Connection: close\r\n\r\n"
        output.write(request.toByteArray(Charsets.ISO_8859_1))
        output.flush()

        val raw = readBoundedResponse(input, maxBytes)
        return PageParser.parseHttpBytes(raw)
    }

    /**
     * Reads at most [maxBytes] bytes of an HTTP response, stopping early once:
     * - `</title>` is observed in the body, OR
     * - the full `Content-Length` body (or no-body status 204/304) has arrived, OR
     * - EOF or a timeout/IO error occurs after reading partial data.
     */
    private fun readBoundedResponse(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 4096))
        val buffer = ByteArray(2048)
        var headSplitEnd = -1
        var expectedTotalBytes: Long? = null

        while (out.size() < maxBytes) {
            val toRead = minOf(buffer.size, maxBytes - out.size())
            val n = try {
                input.read(buffer, 0, toRead)
            } catch (_: IOException) {
                break
            }
            if (n < 0) break
            out.write(buffer, 0, n)

            val current = out.toByteArray()
            if (headSplitEnd < 0) {
                val split = PageParser.findHeaderBodySplit(current)
                if (split != null) {
                    headSplitEnd = split.second
                    expectedTotalBytes = expectedTotalLength(current, split.first, split.second)
                }
            }
            if (headSplitEnd >= 0) {
                if (expectedTotalBytes != null && current.size.toLong() >= expectedTotalBytes) break
                if (containsTitleClose(current, headSplitEnd)) break
            }
        }
        return out.toByteArray()
    }

    private fun expectedTotalLength(bytes: ByteArray, headEnd: Int, bodyStart: Int): Long? {
        val headText = String(bytes, 0, headEnd, Charsets.ISO_8859_1)
        val lines = headText.split('\n').map { it.removeSuffix("\r") }
        val statusLine = lines.firstOrNull { it.isNotBlank() } ?: return null
        val statusCode = statusLine.dropWhile { it != ' ' && it != '\t' }.trimStart().take(3).toIntOrNull()
        if (statusCode == 204 || statusCode == 304) return bodyStart.toLong()
        var contentLength: Long? = null
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            if (name.equals("Transfer-Encoding", ignoreCase = true)) return null
            if (contentLength == null && name.equals("Content-Length", ignoreCase = true)) {
                val len = line.substring(colon + 1).trim().toLongOrNull()
                if (len != null && len >= 0L) contentLength = len
            }
        }
        return contentLength?.let { bodyStart.toLong() + it }
    }

    private fun containsTitleClose(bytes: ByteArray, fromIndex: Int): Boolean {
        if (fromIndex >= bytes.size) return false
        val bodyView = String(bytes, fromIndex, bytes.size - fromIndex, Charsets.ISO_8859_1)
        return bodyView.contains("</title>", ignoreCase = true)
    }

    private fun resolvePorts(address: InetAddress, includeAlternatePorts: Boolean): List<ProbePort> {
        portsFor?.let { return it(address, includeAlternatePorts) }
        return if (includeAlternatePorts) {
            ProbeOptions.STANDARD_PORTS + ProbeOptions.ALTERNATE_PORTS
        } else {
            ProbeOptions.STANDARD_PORTS
        }
    }

    private fun isAllowedAddress(address: InetAddress): Boolean {
        val cls = Scope.classify(address)
        return cls == AddressClass.PRIVATE || (allowLoopback && cls == AddressClass.LOOPBACK)
    }

    private fun pickBestTitle(httpsTitle: String?, httpTitle: String?): String? = when {
        !httpsTitle.isNullOrBlank() && !PageParser.isGenericTitle(httpsTitle) -> httpsTitle
        !httpTitle.isNullOrBlank() && !PageParser.isGenericTitle(httpTitle) -> httpTitle
        !httpsTitle.isNullOrBlank() -> httpsTitle
        !httpTitle.isNullOrBlank() -> httpTitle
        else -> null
    }

    private fun classifyDialFailure(e: DialException): UnreachableReason = when (e.error) {
        ProxyError.VPN_LOCKDOWN -> UnreachableReason.VPN_LOCKDOWN
        ProxyError.NO_LAN_NETWORK -> UnreachableReason.NO_LAN_NETWORK
        ProxyError.TIMEOUT -> UnreachableReason.TIMEOUT
        ProxyError.OUT_OF_SCOPE -> UnreachableReason.OUT_OF_SCOPE
        ProxyError.DNS -> UnreachableReason.DNS_FAILURE
        else -> classifyIoFailure(e.cause ?: e)
    }

    private fun classifyIoFailure(e: Throwable): UnreachableReason {
        for (cause in generateSequence(e) { it.cause }) {
            if (cause is SocketTimeoutException) return UnreachableReason.TIMEOUT
            if (cause is ConnectException) {
                val msg = cause.message.orEmpty()
                if ("refused" in msg.lowercase()) return UnreachableReason.REFUSED
            }
            val msg = cause.message.orEmpty().lowercase()
            if ("timed out" in msg || "timeout" in msg) return UnreachableReason.TIMEOUT
            if ("connection refused" in msg || "econnrefused" in msg) return UnreachableReason.REFUSED
        }
        return UnreachableReason.UNREACHABLE
    }

    private fun mapProxyError(error: ProxyError): UnreachableReason = when (error) {
        ProxyError.OUT_OF_SCOPE -> UnreachableReason.OUT_OF_SCOPE
        ProxyError.DNS -> UnreachableReason.DNS_FAILURE
        ProxyError.NO_LAN_NETWORK -> UnreachableReason.NO_LAN_NETWORK
        ProxyError.VPN_LOCKDOWN -> UnreachableReason.VPN_LOCKDOWN
        ProxyError.TIMEOUT -> UnreachableReason.TIMEOUT
        else -> UnreachableReason.UNREACHABLE
    }

    private data class ParsedSavedAddress(
        val host: String,
        val explicitScheme: RouterScheme?,
        val explicitPort: Int?,
    )

    private fun parseSavedAddress(input: String): ParsedSavedAddress? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val explicitScheme: RouterScheme?
        val withoutScheme: String
        when {
            trimmed.startsWith("https://", ignoreCase = true) -> {
                explicitScheme = RouterScheme.HTTPS
                withoutScheme = trimmed.substring("https://".length)
            }
            trimmed.startsWith("http://", ignoreCase = true) -> {
                explicitScheme = RouterScheme.HTTP
                withoutScheme = trimmed.substring("http://".length)
            }
            "://" in trimmed -> return null // reject non-http(s) schemes
            else -> {
                explicitScheme = null
                withoutScheme = trimmed
            }
        }

        val authorityPart = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authorityPart.isEmpty() || '@' in authorityPart) return null

        val hasExplicitPort = if (authorityPart.startsWith("[")) {
            authorityPart.substringAfter(']', "").startsWith(":")
        } else {
            authorityPart.count { it == ':' } == 1
        }

        // Bare IPv6 literal without brackets, e.g. "fd00::1".
        val normalizedAuthority = if (!authorityPart.startsWith("[") && authorityPart.count { it == ':' } > 1) {
            "[$authorityPart]"
        } else {
            authorityPart
        }

        val defaultPort = if (explicitScheme == RouterScheme.HTTPS) 443 else 80
        val authority = Authority.parse(normalizedAuthority, defaultPort) ?: return null
        return ParsedSavedAddress(
            host = normalizeHost(authority.host),
            explicitScheme = explicitScheme,
            explicitPort = if (hasExplicitPort) authority.port else null,
        )
    }

    private sealed interface HostProbeOutcome {
        data class Found(val result: DiscoveryResult) : HostProbeOutcome
        data class VpnLockdown(val detail: String?) : HostProbeOutcome
        data object NoAnswer : HostProbeOutcome
    }

    private sealed interface PortProbeOutcome {
        data class Open(
            val spec: ProbePort,
            val rttMillis: Long,
            val tls: TlsSummary?,
            val page: ParsedHttpPage?,
        ) : PortProbeOutcome

        data class VpnLockdown(val detail: String?) : PortProbeOutcome
        data object Closed : PortProbeOutcome
    }

    private sealed interface TcpCheckOutcome {
        data class Open(val spec: ProbePort, val rttMillis: Long) : TcpCheckOutcome
        data class Failed(val reason: UnreachableReason, val detail: String?) : TcpCheckOutcome
    }

    private companion object {
        const val CHECK_GRACE_MILLIS = 150L
        val HTTPS_PORTS = setOf(443, 8443)
    }
}
