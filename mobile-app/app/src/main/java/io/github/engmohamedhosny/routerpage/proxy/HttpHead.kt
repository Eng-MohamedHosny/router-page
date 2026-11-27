package io.github.engmohamedhosny.routerpage.proxy

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class Header(val name: String, val value: String)

/**
 * The start line and headers of an HTTP/1.x message, parsed byte by byte as ISO-8859-1 (never
 * UTF-8: some routers put raw legacy-encoding bytes into headers). Lenient with quirky servers.
 * Duplicate headers, their order and their casing are preserved.
 */
class HttpHead(val startLine: String, val headers: List<Header>) {

    fun first(name: String): String? = headers.firstOrNull { it.name.equals(name, ignoreCase = true) }?.value

    fun all(name: String): List<String> =
        headers.filter { it.name.equals(name, ignoreCase = true) }.map { it.value }

    /** Headers without the hop-by-hop ones and without any header named in `Connection:`. */
    fun endToEndHeaders(): List<Header> {
        val listed = all("Connection")
            .flatMap { it.split(',') }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        return headers.filter {
            val lower = it.name.lowercase()
            lower !in HOP_BY_HOP && lower !in listed
        }
    }

    companion object {
        private const val MAX_HEAD_BYTES = 64 * 1024

        val HOP_BY_HOP = setOf(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "proxy-connection",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
        )

        /** Reads one head. Returns null on a clean end of stream before any byte. */
        fun read(input: InputStream): HttpHead? {
            var total = 0
            fun readLine(): String? {
                val line = ByteArrayOutputStream()
                while (true) {
                    val b = input.read()
                    if (b < 0) return if (line.size() == 0 && total == 0) null else throw IOException("truncated head")
                    if (++total > MAX_HEAD_BYTES) throw IOException("head too large")
                    if (b == '\n'.code) break
                    line.write(b)
                }
                // A bare CR or a NUL must not survive into a message we write again.
                return String(line.toByteArray(), Charsets.ISO_8859_1).removeSuffix("\r")
                    .replace('\r', ' ').replace('\u0000', ' ')
            }

            var startLine = readLine() ?: return null
            // Tolerate stray empty lines before the start line (RFC 9112 2.2).
            while (startLine.isEmpty()) startLine = readLine() ?: return null

            val headers = ArrayList<Header>()
            while (true) {
                val line = readLine() ?: throw IOException("truncated head")
                if (line.isEmpty()) break
                if ((line[0] == ' ' || line[0] == '\t') && headers.isNotEmpty()) {
                    val last = headers.removeAt(headers.lastIndex)
                    headers += Header(last.name, last.value + " " + line.trim())
                    continue
                }
                val colon = line.indexOf(':')
                if (colon <= 0) continue // junk line from a quirky server: drop it
                val name = line.substring(0, colon).trim()
                if (name.isEmpty() || name.any { it < ' ' || it == '\u007f' }) continue
                headers += Header(name, line.substring(colon + 1).trim())
            }
            return HttpHead(startLine, headers)
        }

        fun write(output: OutputStream, startLine: String, headers: List<Header>) {
            val text = StringBuilder(startLine).append("\r\n")
            for (h in headers) text.append(h.name).append(": ").append(h.value).append("\r\n")
            text.append("\r\n")
            output.write(text.toString().toByteArray(Charsets.ISO_8859_1))
        }
    }
}
