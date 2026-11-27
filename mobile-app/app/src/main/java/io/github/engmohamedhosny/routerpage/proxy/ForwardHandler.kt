package io.github.engmohamedhosny.routerpage.proxy

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * Forwards an absolute-form plain-HTTP request to a private target (plan §3.2). Minimal for M0:
 * enough for the 307 to https and plain pages.
 *
 * TODO(M1): the full framing rules with a unit test each (request chunked bodies, Expect:
 * 100-continue, malformed headers, trailers, WebSocket upgrade over absolute-form).
 */
internal class ForwardHandler(
    private val scope: Scope,
    private val log: (String) -> Unit,
) {
    fun handle(request: HttpHead, method: String, target: String, clientInput: InputStream, clientOutput: OutputStream) {
        val uri = try {
            URI(target)
        } catch (_: Exception) {
            null
        }
        // URI.host keeps the brackets of an IPv6 literal.
        val host = uri?.host?.let(::normalizeHost)
        if (uri == null || host.isNullOrEmpty() || !"http".equals(uri.scheme, ignoreCase = true)) {
            Responses.error(clientOutput, 400, "Bad Request", "Only absolute http:// requests are forwarded.")
            return
        }
        val port = if (uri.port == -1) 80 else uri.port
        val authority = Authority(host, port)
        val path = (uri.rawPath?.ifEmpty { "/" } ?: "/")
        val originForm = if (uri.rawQuery != null) "$path?${uri.rawQuery}" else path

        val address = when (val decision = scope.check(host)) {
            is ScopeDecision.Refused -> {
                log("forward $method $authority refused: ${decision.reason}")
                Responses.error(clientOutput, 403, "Forbidden", "Only local network addresses are allowed.")
                return
            }
            is ScopeDecision.Allowed -> decision.address
        }
        if (request.first("Transfer-Encoding") != null) {
            Responses.error(clientOutput, 501, "Not Implemented", "Chunked request bodies are not supported yet.")
            return
        }
        val requestLength = request.first("Content-Length")?.trim()?.toLongOrNull() ?: 0L

        // TODO(M1): create the socket from the bound Wi-Fi/Ethernet network (plan §3.5).
        val upstream = Socket()
        try {
            try {
                upstream.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MILLIS)
            } catch (e: IOException) {
                log("forward $method $authority: connect failed")
                Responses.error(clientOutput, 502, "Bad Gateway", "The router did not answer.")
                return
            }
            upstream.soTimeout = READ_TIMEOUT_MILLIS
            upstream.tcpNoDelay = true

            // Host comes from the request target (RFC 9112 3.2.2). Hop-by-hop headers, including
            // Proxy-Authorization (the per-launch secret must never reach the LAN), are dropped.
            val hostValue = if (port == 80) authority.toString().removeSuffix(":80") else authority.toString()
            val headers = listOf(Header("Host", hostValue)) +
                request.endToEndHeaders().filterNot { it.name.equals("Host", ignoreCase = true) } +
                Header("Connection", "close")
            val upstreamOutput = upstream.getOutputStream()
            HttpHead.write(upstreamOutput, "$method $originForm HTTP/1.1", headers)
            copyExactly(clientInput, upstreamOutput, requestLength)
            upstreamOutput.flush()

            relayResponse(method, "$method http://$authority$path", BufferedInputStream(upstream.getInputStream(), BUFFER_BYTES), clientOutput)
        } finally {
            upstream.closeQuietly()
        }
    }

    private fun relayResponse(method: String, label: String, input: InputStream, output: OutputStream) {
        var response: HttpHead
        var status: Int
        while (true) {
            response = HttpHead.read(input) ?: throw IOException("router closed without a response")
            status = response.startLine.split(' ', limit = 3).getOrNull(1)?.toIntOrNull()
                ?: throw IOException("bad status line")
            if (status != 100) break
            HttpHead.write(output, response.startLine, response.endToEndHeaders()) // 100 Continue passes through
            output.flush()
        }
        // Redirects are never followed here: the WebView sees them and decides.
        log("forward $label -> $status")

        val chunked = response.all("Transfer-Encoding").any { it.contains("chunked", ignoreCase = true) }
        val bodyless = method.equals("HEAD", ignoreCase = true) || status < 200 || status == 204 || status == 304
        val length = if (chunked) null else response.first("Content-Length")?.trim()?.toLongOrNull()

        var headers = response.endToEndHeaders() + Header("Connection", "close")
        if (chunked) {
            headers = headers.filterNot { it.name.equals("Content-Length", ignoreCase = true) }
            if (!bodyless) headers = headers + Header("Transfer-Encoding", "chunked")
        }
        HttpHead.write(output, response.startLine, headers)
        when {
            bodyless -> Unit
            chunked -> relayChunked(input, output)
            length != null -> copyExactly(input, output, length)
            else -> input.copyTo(output, BUFFER_BYTES) // body ends when the router closes
        }
        output.flush()
    }

    /** Passes chunked framing through unchanged (trailers are dropped). */
    private fun relayChunked(input: InputStream, output: OutputStream) {
        while (true) {
            val sizeLine = readLine(input)
            val size = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: throw IOException("bad chunk size")
            if (size < 0) throw IOException("bad chunk size")
            output.write("${size.toString(16)}\r\n".toByteArray(Charsets.ISO_8859_1))
            if (size == 0L) {
                while (readLine(input).isNotEmpty()) Unit // trailers
                output.write("\r\n".toByteArray(Charsets.ISO_8859_1))
                return
            }
            copyExactly(input, output, size)
            readLine(input) // the CRLF after the chunk data
            output.write("\r\n".toByteArray(Charsets.ISO_8859_1))
            output.flush()
        }
    }

    private fun readLine(input: InputStream): String {
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) throw IOException("truncated body")
            if (b == '\n'.code) return line.toString().removeSuffix("\r")
            line.append(b.toChar())
            if (line.length > 8192) throw IOException("line too long")
        }
    }

    private fun copyExactly(input: InputStream, output: OutputStream, count: Long) {
        val buffer = ByteArray(BUFFER_BYTES)
        var left = count
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (n < 0) throw IOException("truncated body: $left of $count bytes missing")
            output.write(buffer, 0, n)
            left -= n
        }
    }

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
        const val CONNECT_TIMEOUT_MILLIS = 5_000
        const val READ_TIMEOUT_MILLIS = 30_000
    }
}
