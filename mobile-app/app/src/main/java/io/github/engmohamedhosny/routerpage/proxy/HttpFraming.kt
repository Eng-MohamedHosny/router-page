package io.github.engmohamedhosny.routerpage.proxy

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** How the body of one message is delimited (RFC 9112 section 6). */
sealed interface BodyFraming {
    data object None : BodyFraming
    data object Chunked : BodyFraming
    data class Length(val bytes: Long) : BodyFraming

    /** The body ends when the connection does. Responses only. */
    data object UntilClose : BodyFraming
}

/** The message cannot be delimited safely. */
class FramingException(message: String) : IOException(message)

data class StatusLine(val code: Int, val reasonPhrase: String)

/** An absolute-form `http://` request target. [originForm] is the path and query, byte for byte. */
data class ForwardTarget(val host: String, val port: Int, val originForm: String)

object HttpFraming {

    fun requestFraming(head: HttpHead): BodyFraming {
        val codings = transferCodings(head)
        if (codings.isNotEmpty()) {
            // Without a final "chunked" the end of a request body cannot be found.
            if (codings.last() != "chunked") throw FramingException("unsupported transfer coding")
            return BodyFraming.Chunked
        }
        val length = contentLength(head) ?: return BodyFraming.None
        return if (length == 0L) BodyFraming.None else BodyFraming.Length(length)
    }

    fun responseFraming(method: String, status: Int, head: HttpHead): BodyFraming {
        if (method.equals("HEAD", ignoreCase = true) || status in 100..199 || status == 204 || status == 304) {
            return BodyFraming.None
        }
        val codings = transferCodings(head)
        if (codings.isNotEmpty()) {
            return if (codings.last() == "chunked") BodyFraming.Chunked else BodyFraming.UntilClose
        }
        val length = contentLength(head) ?: return BodyFraming.UntilClose
        return BodyFraming.Length(length)
    }

    /** `identity` is how some old servers say "no transfer coding": it is ignored. */
    fun transferCodings(head: HttpHead): List<String> = head.all("Transfer-Encoding")
        .flatMap { it.split(',') }
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() && it != "identity" }

    /**
     * Null when absent (or blank). Repeats of one value are harmless; different or unreadable
     * values make the message boundary a guess, so they are an error.
     */
    fun contentLength(head: HttpHead): Long? {
        val values = head.all("Content-Length")
            .flatMap { it.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (values.isEmpty()) return null
        val numbers = values.map { value ->
            if (value.length > 18 || !value.all { it in '0'..'9' }) throw FramingException("bad Content-Length")
            value.toLong()
        }.distinct()
        return numbers.singleOrNull() ?: throw FramingException("conflicting Content-Length values")
    }

    /** Lenient: any `HTTP/x`, runs of spaces and a missing reason phrase are accepted. */
    fun parseStatusLine(line: String): StatusLine? {
        if (!line.startsWith("HTTP/", ignoreCase = true)) return null
        val rest = line.dropWhile { it != ' ' && it != '\t' }.trimStart()
        if (rest.takeWhile { it in '0'..'9' }.length != 3) return null
        val after = rest.substring(3)
        if (after.isNotEmpty() && after[0] != ' ' && after[0] != '\t') return null
        return StatusLine(rest.substring(0, 3).toInt(), after.trim())
    }

    /**
     * Not `java.net.URI`: Chromium leaves characters such as `|`, `{` and `}` unescaped, which
     * router CGI links use and URI rejects.
     */
    fun parseTarget(target: String): ForwardTarget? {
        if (!target.startsWith(SCHEME, ignoreCase = true)) return null
        val rest = target.substring(SCHEME.length)
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val authority = Authority.parse(rest.substring(0, end).substringAfterLast('@'), 80) ?: return null
        val host = normalizeHost(authority.host)
        if (host.isEmpty()) return null
        val path = rest.substring(end).substringBefore('#')
        return ForwardTarget(host, authority.port, if (path.startsWith("/")) path else "/$path")
    }

    /** Copies one body. Chunked framing is kept, including chunk extensions and trailers. */
    fun relayBody(framing: BodyFraming, input: InputStream, output: OutputStream, onProgress: () -> Unit = {}) {
        when (framing) {
            BodyFraming.None -> Unit
            BodyFraming.Chunked -> relayChunked(input, output, onProgress)
            is BodyFraming.Length -> copyExactly(input, output, framing.bytes, onProgress)
            BodyFraming.UntilClose -> {
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    output.flush()
                    onProgress()
                }
            }
        }
        output.flush()
    }

    /** Line endings come out as CRLF even from a router that sends bare LF. */
    private fun relayChunked(input: InputStream, output: OutputStream, onProgress: () -> Unit) {
        while (true) {
            val sizeLine = readLine(input)
            val digits = sizeLine.substringBefore(';').trim()
            val size = digits.takeIf { it.isNotEmpty() && it.all(::isHex) }?.toLongOrNull(16)
                ?: throw FramingException("bad chunk size")
            writeLine(output, sizeLine)
            if (size == 0L) break
            copyExactly(input, output, size, onProgress)
            if (readLine(input).isNotEmpty()) throw FramingException("chunk longer than announced")
            writeLine(output, "")
            output.flush()
        }
        var trailerBytes = 0
        while (true) {
            val trailer = readLine(input)
            writeLine(output, trailer)
            if (trailer.isEmpty()) break
            trailerBytes += trailer.length
            if (trailerBytes > MAX_TRAILER_BYTES) throw FramingException("trailers too large")
        }
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun writeLine(output: OutputStream, line: String) {
        output.write("$line\r\n".toByteArray(Charsets.ISO_8859_1))
    }

    private fun readLine(input: InputStream): String {
        val line = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) throw FramingException("truncated body")
            if (b == '\n'.code) break
            line.write(b)
            if (line.size() > MAX_LINE_BYTES) throw FramingException("line too long")
        }
        return String(line.toByteArray(), Charsets.ISO_8859_1).removeSuffix("\r")
    }

    /**
     * Copies up to [count] bytes from [input] to [output], returning how many bytes were copied.
     * Stops cleanly on EOF before [count] (never copies more than [count]); I/O errors still throw.
     */
    fun copyUpTo(
        input: InputStream,
        output: OutputStream,
        count: Long,
        onProgress: () -> Unit = {},
    ): Long {
        val buffer = ByteArray(BUFFER_BYTES)
        var copied = 0L
        while (copied < count) {
            val want = minOf(count - copied, buffer.size.toLong()).toInt()
            val n = input.read(buffer, 0, want)
            if (n < 0) break
            if (n == 0) continue
            output.write(buffer, 0, n)
            output.flush()
            copied += n
            onProgress()
        }
        return copied
    }

    private fun copyExactly(input: InputStream, output: OutputStream, count: Long, onProgress: () -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        var left = count
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (n < 0) throw FramingException("truncated body: $left of $count bytes missing")
            output.write(buffer, 0, n)
            output.flush()
            left -= n
            onProgress()
        }
    }

    private const val SCHEME = "http://"
    private const val BUFFER_BYTES = 64 * 1024
    private const val MAX_LINE_BYTES = 8192
    private const val MAX_TRAILER_BYTES = 32 * 1024
}
