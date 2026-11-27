package io.github.engmohamedhosny.routerpage.proxy

import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * `CONNECT` to a private target (plan §3.2). The first client byte decides: 0x16 starts a TLS
 * handshake, so the proxy terminates it and re-encrypts to the router with the ladder; anything
 * else (ws://) becomes a plain TCP pipe.
 */
internal class ConnectHandler(
    private val scope: Scope,
    private val ladder: TlsLadder,
    private val ca: EphemeralCa,
    private val executor: ExecutorService,
    private val scheduler: ScheduledExecutorService,
    private val log: (String) -> Unit,
) {
    fun handle(target: String, client: Socket, clientInput: InputStream) {
        val clientOutput = client.getOutputStream()
        val authority = Authority.parse(target, 443)
        if (authority == null) {
            Responses.error(clientOutput, 400, "Bad Request", "Bad CONNECT target.")
            return
        }
        val address = when (val decision = scope.check(authority.host)) {
            is ScopeDecision.Refused -> {
                log("CONNECT $authority refused: ${decision.reason}")
                Responses.error(clientOutput, 403, "Forbidden", "Only local network addresses are allowed.")
                return
            }
            is ScopeDecision.Allowed -> decision.address
        }
        clientOutput.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        clientOutput.flush()

        val peekable = PushbackInputStream(clientInput, 1)
        client.soTimeout = FIRST_BYTE_TIMEOUT_MILLIS
        val first = peekable.read()
        if (first < 0) return
        peekable.unread(first)

        if (first == TLS_HANDSHAKE_RECORD) {
            mitm(authority, address, client, peekable)
        } else {
            raw(authority, address, client, peekable)
        }
    }

    /**
     * Downstream first, upstream second. Chromium rejects our untrusted certificate on a new
     * connection before it applies the decision from onReceivedSslError and reconnects; those
     * attempts must not cost an old router an RSA handshake each.
     */
    private fun mitm(authority: Authority, address: InetAddress, client: Socket, clientInput: InputStream) {
        // Mint (and remember) the leaf before the WebView can see it.
        val leaf = ca.leafFor(authority.host)
        // A stalled handshake must not hold the thread for ever.
        val deadline = scheduler.schedule({ client.closeQuietly() }, HANDSHAKE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        val downstream = DownstreamTlsProtocol(clientInput, client.getOutputStream())
        try {
            client.soTimeout = 0
            downstream.accept(DownstreamTlsServer(TlsCryptos.jca, leaf, ca))
        } catch (e: IOException) {
            val causes = generateSequence<Throwable>(e) { it.cause }
                .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" }
            log("CONNECT $authority mitm: webview handshake ended: $causes")
            return
        } finally {
            deadline.cancel(false)
        }
        val upstream = try {
            ladder.connect(address, authority.port, authority.host)
        } catch (e: IOException) {
            // TODO(M1): answer with an error page and diagnostics instead of just closing.
            log("CONNECT $authority mitm: upstream failed: ${e.message}")
            return
        }
        try {
            log("CONNECT $authority mitm: upstream ${upstream.describe()}")
            Pipe(
                PipeEnd(downstream.inputStream, downstream.outputStream, client, downstream::sendCloseNotify),
                PipeEnd(upstream.protocol.inputStream, upstream.protocol.outputStream, upstream.socket),
                executor,
                scheduler,
            ).run()
        } finally {
            upstream.socket.closeQuietly()
        }
    }

    private fun raw(authority: Authority, address: InetAddress, client: Socket, clientInput: InputStream) {
        // TODO(M1): create the socket from the bound Wi-Fi/Ethernet network (plan §3.5).
        val upstream = Socket()
        try {
            upstream.connect(InetSocketAddress(address, authority.port), CONNECT_TIMEOUT_MILLIS)
            upstream.tcpNoDelay = true
            log("CONNECT $authority raw pipe")
            Pipe(
                PipeEnd(clientInput, client.getOutputStream(), client),
                PipeEnd(upstream.getInputStream(), upstream.getOutputStream(), upstream),
                executor,
                scheduler,
            ).run()
        } catch (e: IOException) {
            log("CONNECT $authority raw: ${e.javaClass.simpleName}")
        } finally {
            upstream.closeQuietly()
        }
    }

    private companion object {
        const val TLS_HANDSHAKE_RECORD = 0x16
        const val FIRST_BYTE_TIMEOUT_MILLIS = 60_000
        const val HANDSHAKE_TIMEOUT_MILLIS = 30_000L
        const val CONNECT_TIMEOUT_MILLIS = 5_000
    }
}
