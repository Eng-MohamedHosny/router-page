package io.github.engmohamedhosny.routerpage.proxy

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * `CONNECT` to a private target (plan §3.2). The first client byte decides: 0x16 starts a TLS
 * handshake, so the proxy terminates it and re-encrypts to the router with the ladder; anything
 * else (ws://) becomes a plain TCP pipe.
 *
 * A router that cannot be reached after the tunnel is open is reported as a 502 inside it.
 */
internal class ConnectHandler(private val context: ProxyContext) {

    fun handle(target: String, client: Socket, clientInput: InputStream) {
        val clientOutput = client.getOutputStream()
        val authority = Authority.parse(target, 443)
        if (authority == null) {
            Responses.error(clientOutput, 400, "Bad Request", "Bad CONNECT target.")
            return
        }
        val address = when (val decision = context.scope.check(authority.host)) {
            is ScopeDecision.Refused -> {
                context.failures.failed(authority, decision.error, decision.reason)
                Responses.failure(clientOutput, decision.error)
                return
            }
            is ScopeDecision.Allowed -> decision.address
        }
        val upstreamRef = AtomicReference<Socket?>()
        val aborted = AtomicBoolean(false)
        val abort = {
            if (aborted.compareAndSet(false, true)) {
                client.closeQuietly()
                upstreamRef.get()?.closeQuietly()
            }
        }
        val tunnelLease = context.authGate.register(authority.host, abort)
        try {
            clientOutput.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            clientOutput.flush()

            val peekable = PushbackInputStream(clientInput, 1)
            client.soTimeout = FIRST_BYTE_TIMEOUT_MILLIS
            val first = peekable.read()
            if (first < 0) return
            peekable.unread(first)

            if (first == TLS_HANDSHAKE_RECORD) {
                mitm(authority, address, client, peekable, upstreamRef, aborted)
            } else {
                raw(authority, address, client, peekable, upstreamRef, aborted)
            }
        } finally {
            tunnelLease.close()
        }
    }

    /**
     * Downstream first, upstream second. Chromium rejects our untrusted certificate on a new
     * connection before it applies the decision from onReceivedSslError and reconnects; those
     * attempts must not cost an old router an RSA handshake each.
     */
    private fun mitm(
        authority: Authority,
        address: InetAddress,
        client: Socket,
        clientInput: InputStream,
        upstreamRef: AtomicReference<Socket?>,
        aborted: AtomicBoolean,
    ) {
        // Mint (and remember) the leaf before the WebView can see it.
        val leaf = context.ca.leafFor(authority.host)
        // A stalled handshake must not hold the thread for ever.
        val deadline = context.scheduler.schedule({ client.closeQuietly() }, HANDSHAKE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        val downstream = DownstreamTlsProtocol(clientInput, client.getOutputStream())
        try {
            client.soTimeout = 0
            downstream.accept(DownstreamTlsServer(TlsCryptos.jca, leaf, context.ca))
        } catch (e: IOException) {
            val causes = generateSequence<Throwable>(e) { it.cause }
                .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" }
            context.log("CONNECT $authority mitm: webview handshake ended: $causes")
            return
        } finally {
            deadline.cancel(false)
        }
        if (aborted.get()) return

        fun fail(error: ProxyError, detail: String) {
            context.failures.failed(authority, error, detail)
            val headOnly = awaitRequest(client, downstream.inputStream) ?: return
            Responses.failure(downstream.outputStream, error, status = 502, reason = "Bad Gateway", headOnly = headOnly)
            downstream.sendCloseNotify()
        }

        val upstream = try {
            context.ladder.connect(address, authority.port, authority.host)
        } catch (e: IOException) {
            val error = (e as? LadderException)?.error ?: ProxyError.UNREACHABLE
            return fail(error, e.message ?: "upstream failed")
        }
        var lease: AutoCloseable? = null
        try {
            upstreamRef.set(upstream.socket)
            if (aborted.get()) return
            lease = context.pin.admit(address, authority.port, upstream.certificateDer) {
                upstream.socket.closeQuietly()
                client.closeQuietly()
            }
            if (lease == null) {
                upstream.socket.closeQuietly()
                return fail(ProxyError.PIN_MISMATCH, "the router's certificate is not the pinned one")
            }
            context.failures.succeeded(authority)
            context.log("CONNECT $authority mitm: upstream ${upstream.describe()}")
            context.listener.onUpstreamTls(
                UpstreamTlsInfo(
                    normalizeHost(authority.host), address, authority.port, upstream.rung, upstream.version,
                    upstream.cipherSuite, upstream.secureRenegotiation, upstream.certificateDer,
                ),
            )
            val clientEnd = PipeEnd(downstream.inputStream, downstream.outputStream, client, downstream::sendCloseNotify)
            val serverEnd = PipeEnd(upstream.protocol.inputStream, upstream.protocol.outputStream, upstream.socket)
            if (context.authGate.isGated(authority.host)) {
                context.gatedMitmRelay(authority, clientEnd, serverEnd).run()
            } else {
                context.pipe(clientEnd, serverEnd, upgraded = false).run()
            }
        } finally {
            lease?.close()
            upstream.socket.closeQuietly()
        }
    }

    private fun raw(
        authority: Authority,
        address: InetAddress,
        client: Socket,
        clientInput: InputStream,
        upstreamRef: AtomicReference<Socket?>,
        aborted: AtomicBoolean,
    ) {
        if (aborted.get()) return
        val clientOutput: OutputStream = client.getOutputStream()

        fun fail(error: ProxyError, detail: String) {
            context.failures.failed(authority, error, detail)
            val headOnly = awaitRequest(client, clientInput) ?: return
            Responses.failure(clientOutput, error, status = 502, reason = "Bad Gateway", headOnly = headOnly)
        }

        val upstream = try {
            context.dialer.connect(address, authority.port, context.timeouts.connectMillis)
        } catch (e: DialException) {
            return fail(e.error, e.message ?: "connect failed")
        }
        var lease: AutoCloseable? = null
        try {
            upstreamRef.set(upstream)
            if (aborted.get()) return
            lease = context.pin.admit(address, authority.port, null) {
                upstream.closeQuietly()
                client.closeQuietly()
            }
            if (lease == null) return fail(ProxyError.PIN_MISMATCH, "plaintext tunnel to a pinned port")
            upstream.tcpNoDelay = true
            context.failures.succeeded(authority)
            context.log("CONNECT $authority raw pipe")
            context.pipe(
                PipeEnd(clientInput, clientOutput, client),
                PipeEnd(upstream.getInputStream(), upstream.getOutputStream(), upstream),
                upgraded = true,
            ).run()
        } catch (e: IOException) {
            context.log("CONNECT $authority raw: ${e.javaClass.simpleName}")
        } finally {
            lease?.close()
            upstream.closeQuietly()
        }
    }

    /**
     * Waits for the request the client sends through the open tunnel, so an error can answer it.
     *
     * @return whether it was a HEAD, or null when there is no HTTP request to answer.
     */
    private fun awaitRequest(client: Socket, input: InputStream): Boolean? = try {
        client.soTimeout = TUNNEL_REQUEST_TIMEOUT_MILLIS
        val request = HttpHead.read(input)
        if (request == null || " HTTP/" !in request.startLine) null else request.startLine.startsWith("HEAD ")
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val TLS_HANDSHAKE_RECORD = 0x16
        const val FIRST_BYTE_TIMEOUT_MILLIS = 60_000
        const val HANDSHAKE_TIMEOUT_MILLIS = 30_000L
        const val TUNNEL_REQUEST_TIMEOUT_MILLIS = 10_000
    }
}
