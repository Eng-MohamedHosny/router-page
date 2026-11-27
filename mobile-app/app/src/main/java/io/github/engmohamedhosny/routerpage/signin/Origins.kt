package io.github.engmohamedhosny.routerpage.signin

import java.util.Locale

/** An http(s) origin as `location.origin` spells it: lower case, the default port omitted. */
data class Origin(val scheme: String, val host: String, val port: Int) {
    val https: Boolean get() = scheme == "https"

    override fun toString(): String {
        val name = if (':' in host) "[$host]" else host
        return if (port == defaultPort(scheme)) "$scheme://$name" else "$scheme://$name:$port"
    }

    companion object {
        private val URL = Regex("^(https?)://([^/?#\\\\]*)(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

        /** The origin of an http(s) URL (or of an origin), or null for anything else. */
        fun of(url: String?): Origin? {
            val match = URL.find(url ?: return null) ?: return null
            val scheme = match.groupValues[1].lowercase(Locale.ROOT)
            val authority = match.groupValues[2].substringAfterLast('@')
            val (host, port) = splitAuthority(authority) ?: return null
            return Origin(scheme, host, port ?: defaultPort(scheme))
        }

        /** `host`, `host:port`, `[v6]`, `[v6]:port` or a bare v6 address; the host is normalised. */
        fun splitAuthority(authority: String): Pair<String, Int?>? {
            val host: String
            val portText: String?
            if (authority.startsWith("[")) {
                val end = authority.indexOf(']')
                if (end < 0) return null
                host = authority.substring(1, end)
                val rest = authority.substring(end + 1)
                if (rest.isNotEmpty() && !rest.startsWith(":")) return null
                portText = if (rest.isEmpty()) null else rest.substring(1)
            } else if (authority.count { it == ':' } > 1) {
                host = authority
                portText = null
            } else {
                host = authority.substringBefore(':')
                portText = if (':' in authority) authority.substringAfter(':') else null
            }
            val port = if (portText.isNullOrEmpty()) null else portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val name = normalizeHostName(host)
            if (name.isEmpty() || name.any { it.isWhitespace() || it in "/\\?#@\"'<>" }) return null
            return name to port
        }

        fun normalizeHostName(host: String): String =
            host.trim().removePrefix("[").removeSuffix("]").removeSuffix(".").lowercase(Locale.ROOT)
    }
}

/** A saved router's address as the user typed it: a host, with an optional port. */
data class RouterAddress(val host: String, val port: Int?) {

    /** Where the credential helper is registered: both schemes, since routers move http → https (plan §7). */
    fun helperOrigins(): Set<String> =
        listOf("http", "https").map { Origin(it, host, port ?: Origin.defaultPort(it)).toString() }.toSet()

    /** Whether [other], a host as WebView or a URL gives it, is this router. */
    fun isHost(other: String): Boolean = Origin.splitAuthority(other)?.first == host

    companion object {
        /** Accepts `192.168.1.1`, `router.home:8080` or a pasted `http://…` URL. */
        fun parse(text: String): RouterAddress? {
            val trimmed = text.trim()
            val authority = if ("://" in trimmed) {
                if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return null
                trimmed.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            } else {
                trimmed.removeSuffix("/")
            }
            if ('@' in authority) return null
            val (host, port) = Origin.splitAuthority(authority) ?: return null
            return RouterAddress(host, port)
        }
    }
}
