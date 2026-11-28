package io.github.engmohamedhosny.routerpage.proxy

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Forwards one absolute-form plain-HTTP request to a private target (plan §3.2). One request per
 * connection on both sides. Redirects are never followed: the WebView sees them and decides.
 */
internal class ForwardHandler(private val context: ProxyContext) {

    /** The router stopped reading the request body; its answer may already be waiting. */
    private class UpstreamWriteException(cause: IOException) : IOException(cause)

    fun handle(request: HttpHead, method: String, target: String, client: Socket, clientInput: InputStream) {
        val clientOutput = client.getOutputStream()
        val headOnly = method.equals("HEAD", ignoreCase = true)
        fun badRequest(text: String) = Responses.error(clientOutput, 400, "Bad Request", text, headOnly = headOnly)

        val parsed = HttpFraming.parseTarget(target) ?: return badRequest("Only absolute http:// requests are forwarded.")
        val authority = Authority(parsed.host, parsed.port)

        fun fail(error: ProxyError, detail: String) {
            context.failures.failed(authority, error, detail)
            Responses.failure(clientOutput, error, headOnly = headOnly)
        }

        val address = when (val decision = context.scope.check(parsed.host)) {
            is ScopeDecision.Refused -> return fail(decision.error, decision.reason)
            is ScopeDecision.Allowed -> decision.address
        }
        val framing = try {
            HttpFraming.requestFraming(request)
        } catch (_: FramingException) {
            return badRequest("Bad request framing.")
        }

        val upstream = try {
            context.dialer.connect(address, parsed.port, context.timeouts.connectMillis)
        } catch (e: DialException) {
            return fail(e.error, e.message ?: "connect failed")
        }
        val abort = {
            upstream.closeQuietly()
            client.closeQuietly()
        }
        // A plaintext connection never satisfies an armed pin.
        val lease = context.pin.admit(address, parsed.port, null, abort)
        val tunnelLease = context.authGate.register(parsed.host, abort)
        // Socket timeouts only cover reads; a router that stops reading would block a write.
        val lastProgress = AtomicLong(System.nanoTime())
        val progress = { lastProgress.set(System.nanoTime()) }
        val stall = context.timeouts.stallMillis
        val watchdog = context.scheduler.scheduleWithFixedDelay(
            { if ((System.nanoTime() - lastProgress.get()) / 1_000_000 > stall) abort() },
            stall / 4 + 1, stall / 4 + 1, TimeUnit.MILLISECONDS,
        )
        try {
            if (lease == null) return fail(ProxyError.PIN_MISMATCH, "plaintext request to a pinned port")
            upstream.soTimeout = context.timeouts.readMillis
            upstream.tcpNoDelay = true
            val label = "$method http://$authority${parsed.originForm.substringBefore('?')}"
            val stripAuth = context.authGate.isGated(parsed.host) ||
                (request.first("Host")?.let { context.authGate.isGated(it) } == true)

            try {
                val head = requestHead(request, parsed, authority, framing, stripAuth)
                val upstreamOutput = guarded(upstream.getOutputStream())
                HttpHead.write(upstreamOutput, "$method ${parsed.originForm} HTTP/1.1", head)
                upstreamOutput.flush()
                if (framing != BodyFraming.None) {
                    if (expectsContinue(request)) {
                        clientOutput.write(CONTINUE)
                        clientOutput.flush()
                    }
                    HttpFraming.relayBody(framing, clientInput, upstreamOutput, progress)
                }
            } catch (_: UpstreamWriteException) {
                context.log("forward $label: the router stopped reading the request")
            } catch (_: FramingException) {
                return badRequest("Bad request body.")
            }

            progress()
            val upstreamInput = BufferedInputStream(upstream.getInputStream(), BUFFER_BYTES)
            relayResponse(method, label, authority, upstreamInput, clientOutput, progress)
        } finally {
            watchdog.cancel(false)
            tunnelLease.close()
            lease?.close()
            upstream.closeQuietly()
        }
    }

    /**
     * The proxy answers `Expect: 100-continue` itself: old routers ignore it and wait for the
     * body, while the client waits for them.
     */
    private fun expectsContinue(request: HttpHead): Boolean =
        request.all("Expect").any { it.equals("100-continue", ignoreCase = true) }

    private fun requestHead(
        request: HttpHead,
        target: ForwardTarget,
        authority: Authority,
        framing: BodyFraming,
        stripAuth: Boolean,
    ): List<Header> {
        // Host comes from the request target (RFC 9112 3.2.2). Hop-by-hop headers, including
        // Proxy-Authorization (the per-launch secret must never reach the LAN), are dropped.
        val hostValue = if (target.port == 80) authority.toString().removeSuffix(":80") else authority.toString()
        var strippedAuth = false
        val kept = request.endToEndHeaders().filterNot {
            val dropAuth = stripAuth &&
                it.name.equals("Authorization", ignoreCase = true) &&
                AuthGate.isGatedAuthScheme(it.value)
            if (dropAuth) strippedAuth = true
            dropAuth ||
                it.name.equals("Host", ignoreCase = true) ||
                it.name.equals("Content-Length", ignoreCase = true) ||
                (it.name.equals("Expect", ignoreCase = true) && expectsContinue(request))
        }
        if (strippedAuth) context.log("auth.strip ${context.authGate.canonical(target.host)}")
        val bodyHeaders = when (framing) {
            BodyFraming.Chunked -> chunkedHeaders(request)
            is BodyFraming.Length -> listOf(Header("Content-Length", framing.bytes.toString()))
            // An explicit "Content-Length: 0" is kept: some routers insist on it for a POST.
            else -> if (request.first("Content-Length") != null) listOf(Header("Content-Length", "0")) else emptyList()
        }
        return listOf(Header("Host", hostValue)) + kept + bodyHeaders + Header("Connection", "close")
    }

    private fun chunkedHeaders(head: HttpHead): List<Header> = head.headers.filter {
        it.name.equals("Transfer-Encoding", ignoreCase = true) || it.name.equals("Trailer", ignoreCase = true)
    }

    private fun guarded(output: OutputStream): OutputStream = object : OutputStream() {
        override fun write(b: Int) = guard { output.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = guard { output.write(b, off, len) }
        override fun flush() = guard { output.flush() }
        private fun guard(action: () -> Unit) {
            try {
                action()
            } catch (e: IOException) {
                throw UpstreamWriteException(e)
            }
        }
    }

    private fun relayResponse(
        method: String,
        label: String,
        authority: Authority,
        input: InputStream,
        output: OutputStream,
        progress: () -> Unit,
    ) {
        val headOnly = method.equals("HEAD", ignoreCase = true)

        fun fail(error: ProxyError, detail: String) {
            context.failures.failed(authority, error, detail)
            Responses.failure(output, error, headOnly = headOnly)
        }

        val response: HttpHead
        val status: StatusLine
        val framing: BodyFraming
        try {
            var head: HttpHead
            var line: StatusLine
            var interim = 0
            while (true) {
                head = HttpHead.read(input) ?: return fail(ProxyError.BAD_RESPONSE, "closed without a response")
                line = HttpFraming.parseStatusLine(head.startLine)
                    ?: return fail(ProxyError.BAD_RESPONSE, "bad status line")
                if (line.code !in 100..199) break
                // 101 is impossible (Upgrade was stripped); other interim responses pass through.
                if (line.code == 101 || ++interim > MAX_INTERIM) {
                    return fail(ProxyError.BAD_RESPONSE, "unexpected ${line.code}")
                }
                HttpHead.write(output, statusText(line), responseHeaders(head))
                output.flush()
                progress()
            }
            // A router must not be able to make the WebView answer a proxy challenge.
            if (line.code == 407) return fail(ProxyError.BAD_RESPONSE, "the router asked for proxy authentication")
            framing = HttpFraming.responseFraming(method, line.code, head)
            response = head
            status = line
        } catch (_: SocketTimeoutException) {
            return fail(ProxyError.TIMEOUT, "no response")
        } catch (_: SocketException) {
            return fail(ProxyError.UNREACHABLE, "connection lost before the response")
        } catch (e: IOException) {
            return fail(ProxyError.BAD_RESPONSE, e.message ?: "bad response")
        }

        context.failures.succeeded(authority)
        context.log("forward $label -> ${status.code}")
        // Self-register on plain-http 401 with Basic/Digest (plan §18).
        if (status.code == 401 && AuthGate.hasGatedChallenge(response)) {
            context.authGate.noteAuthChallenge(authority.host)
        }
        val headers = responseHeaders(response).filterNot { it.name.equals("Content-Length", ignoreCase = true) }
        val framingHeaders = when (framing) {
            is BodyFraming.Length -> listOf(Header("Content-Length", framing.bytes.toString()))
            BodyFraming.Chunked -> chunkedHeaders(response)
            // A coding without a final "chunked": the reader still needs to know about it.
            BodyFraming.UntilClose ->
                if (HttpFraming.transferCodings(response).isEmpty()) emptyList() else chunkedHeaders(response)
            BodyFraming.None -> describedLength(headOnly, status.code, response)
        }
        HttpHead.write(output, statusText(status), headers + framingHeaders + Header("Connection", "close"))
        output.flush()
        HttpFraming.relayBody(framing, input, output, progress)
    }

    /** HEAD and 304 describe the entity they did not send. */
    private fun describedLength(headOnly: Boolean, status: Int, response: HttpHead): List<Header> {
        if (!headOnly && status != 304) return emptyList()
        val length = try {
            HttpFraming.contentLength(response)
        } catch (_: FramingException) {
            null
        }
        return if (length == null) emptyList() else listOf(Header("Content-Length", length.toString()))
    }

    private fun statusText(status: StatusLine) = "HTTP/1.1 ${status.code} ${status.reasonPhrase}"

    /** End-to-end headers only, and a router cannot forge the proxy's own error marker. */
    private fun responseHeaders(response: HttpHead): List<Header> =
        response.endToEndHeaders().filterNot { it.name.equals(ProxyError.HEADER, ignoreCase = true) }

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
        const val MAX_INTERIM = 8
        val CONTINUE = "HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
    }
}
