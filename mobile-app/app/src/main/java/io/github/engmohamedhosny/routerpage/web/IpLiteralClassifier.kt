package io.github.engmohamedhosny.routerpage.web

/**
 * Pure, zero-DNS IP literal parser and classifier for the WebView layer (plan §3.1).
 *
 * Intentionally self-contained in `web/` so it never calls `InetAddress.getByName` (which can
 * trigger DNS on WebView threads) and never couples to `proxy/` internals.
 */
object IpLiteralClassifier {

    enum class IpClass { PRIVATE, LOOPBACK, LINK_LOCAL, PUBLIC, RESERVED }

    private val LOCAL_SUFFIXES = listOf(
        ".local",
        ".lan",
        ".home",
        ".home.arpa",
        ".internal",
        ".localdomain",
        ".localhost",
        ".arpa",
    )

    /** Lower-case, strips IPv6 brackets, zone id (`%...`), and a single trailing dot. */
    fun normalizeHost(host: String): String {
        val unbracketed = host.trim().removeSurrounding("[", "]")
        val withoutZone = unbracketed.substringBefore('%')
        return withoutZone.lowercase().removeSuffix(".")
    }

    /**
     * Classifies [host] if it is an IPv4 or IPv6 literal (including IPv4-mapped IPv6 in dotted or
     * hex form). Returns `null` when [host] is a hostname or malformed, without performing DNS.
     */
    fun parseIpLiteral(host: String): IpClass? {
        val h = normalizeHost(host)
        if (h.isEmpty()) return null
        parseIpv4Bytes(h)?.let { return classifyV4(it, 0) }
        if (':' in h) {
            parseIpv6Bytes(h)?.let { return classifyV6(it) }
        }
        return null
    }

    /**
     * True for hostnames that are unambiguously local-only (single-label names like `router` or
     * reserved/private suffixes like `.local`, `.lan`, `.home`, `.home.arpa`, `.localhost`).
     */
    fun isLocalHostname(host: String): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty()) return false
        if ('.' !in h) return true
        return LOCAL_SUFFIXES.any { h.endsWith(it) && h.length > it.length }
    }

    private fun parseIpv4Bytes(text: String): ByteArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            if (!part.all { it in '0'..'9' }) return null
            val value = part.toInt()
            if (value !in 0..255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    /**
     * Pure RFC 4291 / RFC 5952 IPv6 parser supporting `::` zero compression and embedded IPv4
     * tails (e.g. `::ffff:8.8.8.8`, `::ffff:192.168.1.1`, `64:ff9b::192.0.2.33`).
     */
    private fun parseIpv6Bytes(text: String): ByteArray? {
        if (text.isEmpty() || text.contains(":::")) return null

        // Handle an embedded IPv4 suffix if present (e.g. ::ffff:8.8.8.8).
        var working = text
        var embeddedV4: ByteArray? = null
        val lastColon = text.lastIndexOf(':')
        if (lastColon >= 0 && '.' in text.substring(lastColon + 1)) {
            val tail = text.substring(lastColon + 1)
            embeddedV4 = parseIpv4Bytes(tail) ?: return null
            val prefix = text.substring(0, lastColon)
            working = if (prefix.endsWith(":")) "$prefix:" else prefix
        }

        val targetGroups = if (embeddedV4 != null) 6 else 8
        val doubleColonIndex = working.indexOf("::")
        if (doubleColonIndex >= 0 && working.indexOf("::", doubleColonIndex + 2) >= 0) {
            return null // at most one "::"
        }

        val headGroups: List<Int>
        val tailGroups: List<Int>
        if (doubleColonIndex >= 0) {
            val headText = working.substring(0, doubleColonIndex)
            val tailText = working.substring(doubleColonIndex + 2)
            headGroups = if (headText.isEmpty()) emptyList() else parseHexGroups(headText) ?: return null
            tailGroups = if (tailText.isEmpty()) emptyList() else parseHexGroups(tailText) ?: return null
            if (headGroups.size + tailGroups.size >= targetGroups) return null
        } else {
            headGroups = if (working.isEmpty()) emptyList() else parseHexGroups(working) ?: return null
            tailGroups = emptyList()
            if (headGroups.size != targetGroups) return null
        }

        val out = ByteArray(16)
        var pos = 0
        for (g in headGroups) {
            out[pos++] = (g ushr 8).toByte()
            out[pos++] = (g and 0xff).toByte()
        }
        val missingGroups = targetGroups - headGroups.size - tailGroups.size
        pos += missingGroups * 2
        for (g in tailGroups) {
            out[pos++] = (g ushr 8).toByte()
            out[pos++] = (g and 0xff).toByte()
        }
        if (embeddedV4 != null) {
            System.arraycopy(embeddedV4, 0, out, 12, 4)
        }
        return out
    }

    private fun parseHexGroups(segment: String): List<Int>? {
        val parts = segment.split(':')
        val groups = ArrayList<Int>(parts.size)
        for (part in parts) {
            if (part.isEmpty() || part.length > 4) return null
            var value = 0
            for (ch in part) {
                val digit = when (ch) {
                    in '0'..'9' -> ch - '0'
                    in 'a'..'f' -> ch - 'a' + 10
                    else -> return null
                }
                value = (value shl 4) or digit
            }
            groups.add(value)
        }
        return groups
    }

    private fun classifyV4(bytes: ByteArray, offset: Int): IpClass {
        val a = bytes[offset].toInt() and 0xff
        val b = bytes[offset + 1].toInt() and 0xff
        return when {
            a == 10 -> IpClass.PRIVATE
            a == 172 && b in 16..31 -> IpClass.PRIVATE
            a == 192 && b == 168 -> IpClass.PRIVATE
            a == 100 && b in 64..127 -> IpClass.PRIVATE // 100.64.0.0/10 (CGNAT)
            a == 127 -> IpClass.LOOPBACK
            a == 169 && b == 254 -> IpClass.LINK_LOCAL // APIPA
            a == 0 || a >= 224 -> IpClass.RESERVED
            else -> IpClass.PUBLIC
        }
    }

    private fun classifyV6(bytes: ByteArray): IpClass {
        fun zero(from: Int, to: Int) = (from until to).all { bytes[it] == 0.toByte() }
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        return when {
            zero(0, 15) && bytes[15] == 1.toByte() -> IpClass.LOOPBACK
            zero(0, 16) -> IpClass.RESERVED
            // IPv4-mapped ::ffff:a.b.c.d is judged by the IPv4 address it carries.
            zero(0, 10) && bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte() -> classifyV4(bytes, 12)
            (first and 0xfe) == 0xfc -> IpClass.PRIVATE // fc00::/7 (ULA)
            first == 0xfe && (second and 0xc0) == 0x80 -> IpClass.LINK_LOCAL // fe80::/10
            first == 0xff -> IpClass.RESERVED // multicast
            else -> IpClass.PUBLIC
        }
    }
}
