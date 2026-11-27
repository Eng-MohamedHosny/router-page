package io.github.engmohamedhosny.routerpage.discovery

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Facts extracted from a single read-only `GET /` response (capped at 16 KB). */
data class ParsedHttpPage(
    val statusCode: Int?,
    val title: String?,
    val server: String?,
    val authRealm: String?,
)

/**
 * Byte-safe HTTP response parser and best-effort router model guesser, keeping behaviour parity with
 * desktop `browser/src/main/net/scan.ts` while handling charset-odd legacy firmware (such as the
 * Huawei HG531, which mixes ISO-8859-1 headers with raw GB2312 bytes in the HTML body).
 */
object PageParser {

    private const val MAX_TITLE_RAW_BYTES = 300
    private const val MAX_CLEAN_LENGTH = 60

    private val VENDORS: List<Pair<Regex, String>> = listOf(
        Regex("""huawei|mediarouter\.home|\bhg\d{3,4}[a-z]?\b""", RegexOption.IGNORE_CASE) to "Huawei",
        Regex("""zyxel|web-based configurator|\bvmg\d{4}\b|\bamg\d{4}\b|\bemg\d{4}\b""", RegexOption.IGNORE_CASE) to "Zyxel",
        Regex("""tp-?link""", RegexOption.IGNORE_CASE) to "TP-Link",
        Regex("""d-?link""", RegexOption.IGNORE_CASE) to "D-Link",
        Regex("""netgear""", RegexOption.IGNORE_CASE) to "NETGEAR",
        Regex("""\bzte\b|zxhn""", RegexOption.IGNORE_CASE) to "ZTE",
        Regex("""\basus""", RegexOption.IGNORE_CASE) to "ASUS",
        Regex("""mikrotik|routeros""", RegexOption.IGNORE_CASE) to "MikroTik",
        Regex("""linksys""", RegexOption.IGNORE_CASE) to "Linksys",
        Regex("""tenda""", RegexOption.IGNORE_CASE) to "Tenda",
        Regex("""technicolor|thomson""", RegexOption.IGNORE_CASE) to "Technicolor",
        Regex("""sagemcom""", RegexOption.IGNORE_CASE) to "Sagemcom",
        Regex("""draytek|vigor""", RegexOption.IGNORE_CASE) to "DrayTek",
        Regex("""ubiquiti|unifi""", RegexOption.IGNORE_CASE) to "Ubiquiti",
    )

    private val HUAWEI_MODEL = Regex("""\b(HG\d{3,4}[a-z]?|DG\d{4}[a-z]?|DN\d{4}[a-z]?|EG\d{4}[a-z]?|WS\d{4}[a-z]?)\b""", RegexOption.IGNORE_CASE)
    private val ZYXEL_MODEL = Regex("""\b((?:VMG|AMG|EMG|DX)\d{4}(?:-[A-Z]\d{2}[A-Z])?)\b""", RegexOption.IGNORE_CASE)
    private val ZTE_MODEL = Regex("""\b(ZXHN\s+[A-Z]\d{3}[A-Z]?)\b""", RegexOption.IGNORE_CASE)
    private val TPLINK_MODEL = Regex("""\b((?:TD|TL)-[A-Z0-9-]{3,}|Archer\s+[A-Z0-9-]+)\b""", RegexOption.IGNORE_CASE)
    private val DLINK_MODEL = Regex("""\b((?:DSL|DIR)-[A-Z0-9-]{3,})\b""", RegexOption.IGNORE_CASE)

    private val GENERIC_TITLE = Regex(
        """^(|login|log ?in|sign ?in|index|home|welcome|document|untitled|main|router|web ?ui|\d{3}\b.*|object moved|moved permanently|temporary redirect|found|redirect.*|welcome to the web-based configurator)$""",
        RegexOption.IGNORE_CASE,
    )

    private val TITLE_OPEN = Regex("""<title(?:\s[^>]*)?>""", RegexOption.IGNORE_CASE)
    private val TITLE_CLOSE = Regex("""</title>""", RegexOption.IGNORE_CASE)
    private val CONTENT_TYPE_CHARSET = Regex("""charset\s*=\s*"?([A-Za-z0-9._-]+)"?""", RegexOption.IGNORE_CASE)
    private val META_CHARSET = Regex("""<meta[^>]+charset\s*=\s*["']?\s*([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)
    private val AUTH_REALM = Regex("""realm\s*=\s*"([^"]{1,120})"""", RegexOption.IGNORE_CASE)
    private val NUMERIC_ENTITY = Regex("""&#(?:x([0-9a-fA-F]{1,6})|(\d{1,7}));""")

    /** Parses raw bytes from a `GET /` HTTP response (status line, headers, and up to 16 KB body). */
    fun parseHttpBytes(raw: ByteArray): ParsedHttpPage {
        if (raw.isEmpty()) return ParsedHttpPage(null, null, null, null)

        val split = findHeaderBodySplit(raw)
        val headBytes = if (split == null) raw else raw.copyOfRange(0, split.first)
        val rawBodyBytes = if (split == null) ByteArray(0) else raw.copyOfRange(split.second, raw.size)

        // HTTP headers are always decoded byte-for-byte as ISO-8859-1.
        val headText = String(headBytes, Charsets.ISO_8859_1)
        val lines = headText.split('\n').map { it.removeSuffix("\r") }
        val statusCode = lines.firstOrNull { it.isNotBlank() }?.let(::parseStatusCode)

        var server: String? = null
        var contentType: String? = null
        var transferEncoding: String? = null
        var wwwAuth: String? = null

        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            when {
                server == null && name.equals("Server", ignoreCase = true) -> server = clean(value).ifEmpty { null }
                contentType == null && name.equals("Content-Type", ignoreCase = true) -> contentType = value
                transferEncoding == null && name.equals("Transfer-Encoding", ignoreCase = true) -> transferEncoding = value
                wwwAuth == null && name.equals("WWW-Authenticate", ignoreCase = true) -> wwwAuth = value
            }
        }

        val authRealm = wwwAuth?.let { AUTH_REALM.find(it)?.groupValues?.get(1) }?.let(::clean)?.ifEmpty { null }

        val bodyBytes = if (transferEncoding?.contains("chunked", ignoreCase = true) == true) {
            dechunkLenient(rawBodyBytes)
        } else {
            rawBodyBytes
        }

        val headerCharset = contentType?.let { CONTENT_TYPE_CHARSET.find(it)?.groupValues?.get(1) }
        val title = extractTitle(bodyBytes, headerCharset)

        return ParsedHttpPage(
            statusCode = statusCode,
            title = title,
            server = server,
            authRealm = authRealm,
        )
    }

    /**
     * Best-effort human label / model guess (e.g. `"Huawei HG531"`, `"Zyxel VMG3625"`), or null
     * when the response carries nothing useful.
     */
    fun guessModel(
        title: String? = null,
        server: String? = null,
        certSubject: String? = null,
        authRealm: String? = null,
    ): String? {
        val cleanTitle = clean(title)
        val cleanServer = clean(server)
        val cleanRealm = clean(authRealm)
        val haystack = listOfNotNull(cleanTitle, cleanServer, certSubject, cleanRealm)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        HUAWEI_MODEL.find(haystack)?.groupValues?.get(1)?.let { m ->
            val formatted = if (m.length > 5 && m[m.lastIndex].isLetter()) {
                m.dropLast(1).uppercase() + m.last().lowercase()
            } else {
                m.uppercase()
            }
            return "Huawei $formatted"
        }
        ZYXEL_MODEL.find(haystack)?.groupValues?.get(1)?.let { m ->
            return "Zyxel ${m.uppercase()}"
        }
        ZTE_MODEL.find(haystack)?.groupValues?.get(1)?.let { m ->
            return "ZTE ${m.replace(Regex("\\s+"), " ").uppercase()}"
        }
        TPLINK_MODEL.find(haystack)?.groupValues?.get(1)?.let { m ->
            return "TP-Link $m"
        }
        DLINK_MODEL.find(haystack)?.groupValues?.get(1)?.let { m ->
            return "D-Link ${m.uppercase()}"
        }

        if (cleanTitle.isNotEmpty() && !isGenericTitle(cleanTitle)) return cleanTitle
        val vendor = VENDORS.firstOrNull { (re, _) -> re.containsMatchIn(haystack) }?.second
        if (vendor != null) return "$vendor router"
        if (cleanRealm.isNotEmpty() && !isGenericTitle(cleanRealm)) return cleanRealm
        return cleanServer.ifEmpty { null }
    }

    internal fun isGenericTitle(title: String?): Boolean {
        val cleaned = clean(title)
        return cleaned.isEmpty() || GENERIC_TITLE.matches(cleaned)
    }

    internal fun clean(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val code = ch.code
            if (code in 0x00..0x1F || code in 0x7F..0x9F || ch == '\uFFFD') {
                sb.append(' ')
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
            .replace(Regex("\\s+"), " ")
            // Strip decorative framing such as ".::Welcome to the Web-Based Configurator::."
            .replace(Regex("""^[\s.:|*~=_-]+|[\s.:|*~=_-]+$"""), "")
            .take(MAX_CLEAN_LENGTH)
    }

    /**
     * Locates `<title>...</title>` on an ISO-8859-1 1:1 byte view so raw GB2312 or malformed UTF-8
     * bytes elsewhere in the HTML document never break tag scanning, then decodes only the title
     * slice using the declared charset (or safe UTF-8 / GBK / ISO-8859-1 fallback).
     */
    private fun extractTitle(bodyBytes: ByteArray, headerCharset: String?): String? {
        if (bodyBytes.isEmpty()) return null
        val latin1View = String(bodyBytes, Charsets.ISO_8859_1)
        val openMatch = TITLE_OPEN.find(latin1View) ?: return null
        val start = openMatch.range.last + 1
        val searchEnd = minOf(latin1View.length, start + MAX_TITLE_RAW_BYTES)
        val closeMatch = TITLE_CLOSE.find(latin1View, startIndex = start)
        val end = if (closeMatch != null && closeMatch.range.first <= searchEnd) {
            closeMatch.range.first
        } else {
            return null
        }
        if (end <= start) return null

        val titleBytes = bodyBytes.copyOfRange(start, end)
        val metaCharset = META_CHARSET.find(latin1View.substring(0, minOf(latin1View.length, 2048)))
            ?.groupValues?.get(1)
        val decoded = decodeTitleBytes(titleBytes, headerCharset, metaCharset)
        val cleaned = clean(decodeEntities(decoded))
        return cleaned.ifEmpty { null }
    }

    private fun decodeTitleBytes(bytes: ByteArray, headerCharset: String?, metaCharset: String?): String {
        // Pure ASCII needs no charset guess at all.
        if (bytes.all { (it.toInt() and 0x80) == 0 }) {
            return String(bytes, Charsets.US_ASCII)
        }

        // Prefer an explicit GB2312/GBK/GB18030 meta or header charset (common on Huawei/ZTE).
        val declared = (metaCharset ?: headerCharset)?.trim()?.lowercase()
        if (declared != null && (declared.startsWith("gb") || declared == "cp936" || declared == "ms936")) {
            resolveCharset(declared)?.let { cs ->
                return decodeLenient(bytes, cs)
            }
        }

        // Valid UTF-8 takes priority when the bytes are actually well-formed UTF-8.
        tryStrictDecode(bytes, Charsets.UTF_8)?.let { return it }

        // Explicit non-UTF-8 charset (e.g. windows-1256, iso-8859-1) if supported.
        if (declared != null && declared != "utf-8" && declared != "utf8") {
            resolveCharset(declared)?.let { cs ->
                // If header claimed ISO-8859-1 but bytes look like raw GB2312 pairs (as on HG531),
                // keep ASCII runs intact and replace undecodable high-byte control chars cleanly.
                if (declared == "iso-8859-1" || declared == "latin1" || declared == "latin-1") {
                    if (looksLikeGb2312(bytes)) {
                        resolveCharset("gb18030")?.let { gb -> return decodeLenient(bytes, gb) }
                    }
                }
                return decodeLenient(bytes, cs)
            }
        }

        // Unmarked raw GB2312 bytes (e.g. HG531 with no charset header).
        if (looksLikeGb2312(bytes)) {
            resolveCharset("gb18030")?.let { gb -> return decodeLenient(bytes, gb) }
        }

        // Last resort: ISO-8859-1 preserves every ASCII byte and never throws.
        return String(bytes, Charsets.ISO_8859_1)
    }

    /** Heuristic: non-ASCII runs consist exclusively of valid GB2312 2-byte pairs (`0xA1..0xFE`, `0xA1..0xFE`). */
    private fun looksLikeGb2312(bytes: ByteArray): Boolean {
        var i = 0
        var pairs = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xff
            if (b < 0x80) {
                i++
            } else {
                if (i + 1 >= bytes.size) return false
                val b2 = bytes[i + 1].toInt() and 0xff
                if (b !in 0xA1..0xF7 || b2 !in 0xA1..0xFE) return false
                pairs++
                i += 2
            }
        }
        return pairs > 0
    }

    private fun resolveCharset(name: String): Charset? = runCatching {
        val normalized = when (name.lowercase()) {
            "gb2312", "gbk" -> "GB18030"
            else -> name
        }
        if (Charset.isSupported(normalized)) {
            Charset.forName(normalized)
        } else if (Charset.isSupported(name)) {
            Charset.forName(name)
        } else {
            null
        }
    }.getOrNull()

    private fun tryStrictDecode(bytes: ByteArray, charset: Charset): String? = runCatching {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun decodeLenient(bytes: ByteArray, charset: Charset): String =
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
            .decode(ByteBuffer.wrap(bytes))
            .toString()

    private fun decodeEntities(text: String): String {
        val named = text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'", ignoreCase = true)
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        return NUMERIC_ENTITY.replace(named) { m ->
            val codePoint = if (m.groupValues[1].isNotEmpty()) {
                m.groupValues[1].toIntOrNull(16)
            } else {
                m.groupValues[2].toIntOrNull(10)
            }
            if (codePoint != null && codePoint in 0x20..0x10FFFF && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                " "
            }
        }
    }

    private fun parseStatusCode(line: String): Int? {
        if (!line.startsWith("HTTP/", ignoreCase = true)) return null
        val rest = line.dropWhile { it != ' ' && it != '\t' }.trimStart()
        val digits = rest.takeWhile { it in '0'..'9' }
        return if (digits.length == 3) digits.toIntOrNull() else null
    }

    /** Returns `(headEndExclusive, bodyStartInclusive)` for `\r\n\r\n` or `\n\n`, or null if incomplete. */
    internal fun findHeaderBodySplit(bytes: ByteArray): Pair<Int, Int>? {
        for (i in 0 until bytes.size - 1) {
            if (i + 3 < bytes.size &&
                bytes[i] == '\r'.code.toByte() &&
                bytes[i + 1] == '\n'.code.toByte() &&
                bytes[i + 2] == '\r'.code.toByte() &&
                bytes[i + 3] == '\n'.code.toByte()
            ) {
                return i to (i + 4)
            }
            if (bytes[i] == '\n'.code.toByte() && bytes[i + 1] == '\n'.code.toByte()) {
                return i to (i + 2)
            }
        }
        return null
    }

    /** Lenient HTTP/1.1 chunked decoder that tolerates truncation at the 16 KB read cap. */
    private fun dechunkLenient(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(raw.size)
        var pos = 0
        while (pos < raw.size) {
            val lineEnd = indexOfNewline(raw, pos) ?: break
            val sizeStr = String(raw, pos, lineEnd - pos, Charsets.ISO_8859_1)
                .removeSuffix("\r")
                .substringBefore(';')
                .trim()
            val chunkSize = sizeStr.toIntOrNull(16) ?: return raw
            pos = lineEnd + 1
            if (chunkSize == 0) break
            val available = minOf(chunkSize, raw.size - pos)
            if (available > 0) {
                out.write(raw, pos, available)
                pos += available
            }
            if (available < chunkSize) break // truncated at 16 KB cap
            // Skip trailing CRLF / LF after chunk data.
            if (pos < raw.size && raw[pos] == '\r'.code.toByte()) pos++
            if (pos < raw.size && raw[pos] == '\n'.code.toByte()) pos++
        }
        return if (out.size() > 0) out.toByteArray() else raw
    }

    private fun indexOfNewline(bytes: ByteArray, from: Int): Int? {
        for (i in from until bytes.size) {
            if (bytes[i] == '\n'.code.toByte()) return i
        }
        return null
    }
}
