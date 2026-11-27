package io.github.engmohamedhosny.routerpage.downloads

import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Resolves safe download filenames from HTTP `Content-Disposition` (RFC 6266 / RFC 5987), URL path,
 * and MIME type. Pure JVM logic (Android [MimeTypeMap] is queried only as an optional fallback).
 */
object FilenameResolver {

    const val DEFAULT_BASE_NAME = "download"
    const val DEFAULT_MIME_TYPE = "application/octet-stream"
    const val MAX_FILENAME_LENGTH = 128

    /**
     * Picks the best safe filename in priority order:
     * 1. `Content-Disposition` (`filename*` before `filename`, per RFC 6266 §4.3);
     * 2. last non-empty path segment of [url];
     * 3. [defaultBaseName].
     *
     * Appends an extension inferred from [mimeType] when the resolved name has none.
     */
    fun resolve(
        contentDisposition: String? = null,
        url: String? = null,
        mimeType: String? = null,
        defaultBaseName: String = DEFAULT_BASE_NAME,
    ): String {
        val fromHeader = parseContentDispositionFilename(contentDisposition)?.let { sanitize(it) }
        val fromUrl = if (fromHeader == null) filenameFromUrl(url)?.let { sanitize(it) } else null
        val fallback = sanitize(defaultBaseName) ?: DEFAULT_BASE_NAME
        val chosen = fromHeader ?: fromUrl ?: fallback

        if (hasExtension(chosen)) return chosen
        val ext = extensionForMimeType(mimeType) ?: return chosen
        return appendExtension(chosen, ext, MAX_FILENAME_LENGTH)
    }

    /**
     * Parses `Content-Disposition` per RFC 6266 / RFC 5987:
     * - `filename*` (ext-value: `charset'lang'pct-encoded`) takes precedence over `filename`;
     * - supports quoted strings with `\"` / `\\` escapes, tokens, and semicolons inside quotes;
     * - handles raw ISO-8859-1 bytes (as read by `HttpHead`) as well as raw UTF-8 byte sequences
     *   in legacy quoted `filename` values.
     */
    fun parseContentDispositionFilename(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null

        val params = parseParameters(contentDisposition)
        var extFilename: String? = null
        var plainFilename: String? = null

        for ((rawName, rawValue, wasQuoted) in params) {
            val name = rawName.lowercase(Locale.ROOT)
            if (name == "filename*" && extFilename == null) {
                val decoded = decodeRfc5987(rawValue)
                if (!decoded.isNullOrBlank()) extFilename = decoded
            } else if (name == "filename" && plainFilename == null) {
                val decoded = decodeLegacyFilename(rawValue, wasQuoted)
                if (decoded.isNotBlank()) plainFilename = decoded
            }
        }
        return extFilename ?: plainFilename
    }

    /** Extracts and percent-decodes the last non-empty path segment of an http(s) URL. */
    fun filenameFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        val noFragment = trimmed.substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        val afterScheme = noQuery.indexOf("://").let { idx ->
            if (idx >= 0) noQuery.substring(idx + 3) else noQuery
        }
        val pathStart = afterScheme.indexOf('/')
        if (pathStart < 0) return null
        val path = afterScheme.substring(pathStart)
        val segment = path.split('/').lastOrNull { it.isNotEmpty() } ?: return null
        if (segment == "." || segment == "..") return null
        return decodePercentEncodedBytes(segment, Charsets.UTF_8, fallback = Charsets.ISO_8859_1)
    }

    /**
     * Strips directory prefixes, control/bidi characters, and filesystem-unsafe characters, and
     * caps length (preserving the extension). Returns `null` when nothing usable remains.
     */
    fun sanitize(raw: String?, maxLength: Int = MAX_FILENAME_LENGTH): String? {
        if (raw.isNullOrBlank()) return null

        // RFC 6266 §4.3: ignore any directory path supplied by the server.
        val base = raw
            .replace('\u0000', ' ')
            .substringAfterLast('/')
            .substringAfterLast('\\')

        val out = StringBuilder(base.length)
        for (c in base) {
            when {
                isDisallowedControlOrBidi(c) -> Unit
                c in UNSAFE_FILENAME_CHARS -> out.append('_')
                c.isWhitespace() -> out.append(' ')
                else -> out.append(c)
            }
        }

        // Collapse whitespace runs, strip leading dots (blocks `.`, `..`, `.hidden`) and trailing dots/spaces.
        val cleaned = out.toString()
            .replace(MULTI_SPACE, " ")
            .trim()
            .trimStart('.')
            .trimEnd('.', ' ')
            .trim()

        if (cleaned.isEmpty()) return null
        if (cleaned.all { it == '_' }) return null
        return truncatePreservingExtension(cleaned, maxLength.coerceAtLeast(8))
    }

    /** Returns a clean `type/subtype` MIME type suitable for `ACTION_CREATE_DOCUMENT`. */
    fun normalizeMimeType(mimeType: String?, filename: String? = null): String {
        val base = stripMimeParameters(mimeType)
        if (base != null && base != "*/*" && !base.endsWith("/*")) return base
        val ext = filename?.let(::extractExtension)
        if (ext != null) {
            mimeTypeForExtension(ext)?.let { return it }
        }
        return DEFAULT_MIME_TYPE
    }

    /** Lowercase extension (without dot) for [mimeType], or null when unknown. */
    fun extensionForMimeType(mimeType: String?): String? {
        val base = stripMimeParameters(mimeType) ?: return null
        MIME_TO_EXT[base]?.let { return it }
        return runCatching {
            MimeTypeMap.getSingleton()?.getExtensionFromMimeType(base)?.lowercase(Locale.ROOT)
        }.getOrNull()?.takeIf { it.isNotBlank() && it.all(::isSafeExtensionChar) }
    }

    /** Lowercase MIME type for a file extension (with or without leading dot), or null when unknown. */
    fun mimeTypeForExtension(extension: String): String? {
        val ext = extension.trim().removePrefix(".").lowercase(Locale.ROOT)
        if (ext.isEmpty()) return null
        EXT_TO_MIME[ext]?.let { return it }
        return runCatching {
            MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)?.lowercase(Locale.ROOT)
        }.getOrNull()?.takeIf { '/' in it }
    }

    // ------------------------------------------------------------------ Content-Disposition parser

    private data class Param(val name: String, val value: String, val wasQuoted: Boolean)

    private fun parseParameters(header: String): List<Param> {
        val params = ArrayList<Param>()
        var i = 0
        val n = header.length

        // Skip disposition type (e.g., "attachment") up to the first ';' outside quotes.
        while (i < n && header[i] != ';') i++

        while (i < n) {
            while (i < n && (header[i] == ';' || header[i].isWhitespace())) i++
            if (i >= n) break

            val nameStart = i
            while (i < n && header[i] != '=' && header[i] != ';') i++
            val name = header.substring(nameStart, i).trim()
            if (i >= n || header[i] == ';') continue
            i++ // skip '='

            while (i < n && header[i].isWhitespace()) i++
            if (i >= n) break

            val value: String
            val wasQuoted: Boolean
            if (header[i] == '"') {
                wasQuoted = true
                i++ // skip opening quote
                val sb = StringBuilder()
                while (i < n) {
                    val c = header[i++]
                    if (c == '\\' && i < n) {
                        val next = header[i]
                        if (next == '"' || next == '\\') {
                            sb.append(next)
                            i++
                        } else {
                            // Preserve raw backslashes in legacy Windows paths like "C:\Windows\system.ini".
                            sb.append(c)
                        }
                    } else if (c == '"') {
                        break
                    } else {
                        sb.append(c)
                    }
                }
                value = sb.toString()
                // Advance to next ';'
                while (i < n && header[i] != ';') i++
            } else {
                wasQuoted = false
                val valStart = i
                while (i < n && header[i] != ';') i++
                value = header.substring(valStart, i).trim()
            }

            if (name.isNotEmpty()) {
                params += Param(name, value, wasQuoted)
            }
        }
        return params
    }

    /** Decodes RFC 5987 `charset'language'value-chars` (also tolerating accidental quotes). */
    private fun decodeRfc5987(raw: String): String? {
        val trimmed = raw.trim().removeSurrounding("\"")
        val firstQuote = trimmed.indexOf('\'')
        if (firstQuote <= 0) return null
        val secondQuote = trimmed.indexOf('\'', firstQuote + 1)
        if (secondQuote < 0) return null

        val charsetName = trimmed.substring(0, firstQuote).trim()
        val encoded = trimmed.substring(secondQuote + 1)
        val charset = resolveCharset(charsetName) ?: return null
        return decodePercentEncodedBytes(encoded, charset, fallback = Charsets.ISO_8859_1)
    }

    /**
     * Decodes a `filename` parameter value. `HttpHead` reads HTTP headers byte-for-byte as
     * ISO-8859-1:
     * - If the string contains characters > 0xFF (already Unicode, e.g. from Android WebView),
     *   return it unchanged.
     * - If it contains bytes 0x80..0xFF and those raw bytes are valid multi-byte UTF-8, decode as
     *   UTF-8; otherwise preserve as ISO-8859-1.
     */
    private fun decodeLegacyFilename(raw: String, wasQuoted: Boolean): String {
        val value = if (wasQuoted) raw else raw.trim()
        var hasHighLatin1 = false
        for (c in value) {
            if (c.code > 0xFF) return value // already decoded Unicode
            if (c.code >= 0x80) hasHighLatin1 = true
        }
        if (!hasHighLatin1) return value

        val rawBytes = ByteArray(value.length) { value[it].code.toByte() }
        val strictUtf8 = decodeStrict(rawBytes, Charsets.UTF_8)
        return strictUtf8 ?: value
    }

    private fun decodePercentEncodedBytes(
        input: String,
        primary: Charset,
        fallback: Charset,
    ): String {
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '%' && i + 2 < input.length) {
                val hi = hexDigit(input[i + 1])
                val lo = hexDigit(input[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            if (c.code <= 0x7F) {
                out.write(c.code)
            } else {
                out.write(c.toString().toByteArray(primary))
            }
            i++
        }
        val bytes = out.toByteArray()
        return decodeStrict(bytes, primary) ?: String(bytes, fallback)
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: Exception) {
        null
    }

    private fun resolveCharset(name: String): Charset? = when (name.lowercase(Locale.ROOT)) {
        "utf-8", "utf8" -> Charsets.UTF_8
        "iso-8859-1", "iso8859-1", "latin1", "latin-1" -> Charsets.ISO_8859_1
        "us-ascii", "ascii" -> Charsets.US_ASCII
        else -> runCatching { Charset.forName(name) }.getOrNull()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun stripMimeParameters(mimeType: String?): String? {
        if (mimeType.isNullOrBlank()) return null
        val base = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val slash = base.indexOf('/')
        if (slash <= 0 || slash == base.lastIndex || base.indexOf('/', slash + 1) >= 0) return null
        if (base.any { it.isWhitespace() }) return null
        return base
    }

    private fun hasExtension(filename: String): Boolean = extractExtension(filename) != null

    private fun extractExtension(filename: String): String? {
        val dot = filename.lastIndexOf('.')
        if (dot <= 0 || dot == filename.lastIndex) return null
        val ext = filename.substring(dot + 1)
        if (ext.length > 10 || !ext.all(::isSafeExtensionChar)) return null
        return ext.lowercase(Locale.ROOT)
    }

    private fun appendExtension(filename: String, ext: String, maxLength: Int): String {
        val suffix = ".$ext"
        val maxBase = (maxLength - suffix.length).coerceAtLeast(1)
        val stem = if (filename.length > maxBase) filename.substring(0, maxBase).trimEnd('.', ' ') else filename
        return (stem.ifEmpty { DEFAULT_BASE_NAME }) + suffix
    }

    private fun truncatePreservingExtension(filename: String, maxLength: Int): String {
        if (filename.length <= maxLength) return filename
        val ext = extractExtension(filename)
        if (ext != null) {
            val suffix = ".$ext"
            val stemMax = (maxLength - suffix.length).coerceAtLeast(1)
            val stem = filename.substring(0, filename.length - suffix.length)
                .take(stemMax)
                .trimEnd('.', ' ')
            if (stem.isNotEmpty()) return stem + suffix
        }
        return filename.take(maxLength).trimEnd('.', ' ')
    }

    private fun isSafeExtensionChar(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    private fun isDisallowedControlOrBidi(c: Char): Boolean {
        val code = c.code
        return code < 0x20 ||
            code == 0x7F ||
            code in 0x80..0x9F ||
            code in 0x202A..0x202E || // LRE, RLE, PDF, LRO, RLO
            code in 0x2066..0x2069 || // LRI, RLI, FSI, PDI
            code == 0x200E || // LRM
            code == 0x200F || // RLM
            code == 0xFEFF // BOM
    }

    private val UNSAFE_FILENAME_CHARS = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
    private val MULTI_SPACE = Regex("\\s+")

    private val MIME_TO_EXT = mapOf(
        "application/octet-stream" to "bin",
        "application/xml" to "xml",
        "text/xml" to "xml",
        "application/json" to "json",
        "text/plain" to "txt",
        "text/html" to "html",
        "text/csv" to "csv",
        "text/x-log" to "log",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/gzip" to "gz",
        "application/x-gzip" to "gz",
        "application/x-tar" to "tar",
        "application/x-bzip2" to "bz2",
        "application/x-config" to "cfg",
        "application/x-router-config" to "cfg",
        "application/x-x509-ca-cert" to "crt",
        "application/pkix-cert" to "crt",
        "application/x-pem-file" to "pem",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/svg+xml" to "svg",
    )

    private val EXT_TO_MIME = mapOf(
        "bin" to "application/octet-stream",
        "cfg" to "application/octet-stream",
        "conf" to "text/plain",
        "rom" to "application/octet-stream",
        "img" to "application/octet-stream",
        "xml" to "application/xml",
        "json" to "application/json",
        "txt" to "text/plain",
        "log" to "text/plain",
        "html" to "text/html",
        "htm" to "text/html",
        "csv" to "text/csv",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "gz" to "application/gzip",
        "tar" to "application/x-tar",
        "bz2" to "application/x-bzip2",
        "crt" to "application/x-x509-ca-cert",
        "cer" to "application/pkix-cert",
        "pem" to "application/x-pem-file",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "svg" to "image/svg+xml",
    )
}
