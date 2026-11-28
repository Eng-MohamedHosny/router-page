package io.github.engmohamedhosny.routerpage.proxy

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Canonical bare host for HTTP auth gating (plan §18): trimmed, lower-case, port stripped,
 * IPv6 brackets and trailing dot removed. Returns empty string for blank inputs.
 */
fun canonicalAuthHost(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val host = when {
        trimmed.startsWith("[") -> {
            val end = trimmed.indexOf(']')
            if (end >= 0) trimmed.substring(1, end) else trimmed.removePrefix("[")
        }
        // Exactly one colon means host:port (bare IPv6 literals have at least two colons).
        trimmed.count { it == ':' } == 1 -> trimmed.substringBefore(':')
        else -> trimmed
    }
    return normalizeHost(host)
}

/**
 * Thread-safe state and active-tunnel registry for the proxy-side HTTP auth cache gate (plan §18).
 *
 * - [hostsWithAuthCache] holds every canonical host that challenged for HTTP auth in this process.
 * - [authArmed] holds the canonical hosts the current session has authorized.
 * - A host is *gated* when it is in [hostsWithAuthCache] and NOT in [authArmed].
 *
 * Never logs credentials, realms, nonces, or header values; emits only coarse events.
 */
internal class AuthGate(private val log: (String) -> Unit) {

    private class LiveConnection(val host: String, val abort: () -> Unit) {
        private val closed = AtomicBoolean(false)

        fun closeOnce() {
            if (closed.compareAndSet(false, true)) abort()
        }
    }

    private val stateLock = Any()
    private val hostsWithAuthCache = HashSet<String>()
    private val authArmed = HashSet<String>()

    private val liveLock = Any()
    private val live = HashSet<LiveConnection>()

    fun canonical(host: String): String = canonicalAuthHost(host)

    fun noteAuthChallenge(host: String) {
        val key = canonicalAuthHost(host)
        if (key.isEmpty()) return
        val added = synchronized(stateLock) { hostsWithAuthCache.add(key) }
        if (added) log("auth.gate.on $key")
    }

    fun armAuth(host: String) {
        val key = canonicalAuthHost(host)
        if (key.isEmpty()) return
        synchronized(stateLock) { authArmed.add(key) }
    }

    fun disarmAuth(host: String) {
        val key = canonicalAuthHost(host)
        if (key.isEmpty()) return
        synchronized(stateLock) { authArmed.remove(key) }
    }

    fun isGated(host: String): Boolean {
        val key = canonicalAuthHost(host)
        if (key.isEmpty()) return false
        return synchronized(stateLock) { key in hostsWithAuthCache && key !in authArmed }
    }

    /** Registers a live connection (any port) so [closeTunnels] can tear down both ends. */
    fun register(host: String, abort: () -> Unit): AutoCloseable {
        val key = canonicalAuthHost(host)
        if (key.isEmpty()) return AutoCloseable {}
        val entry = LiveConnection(key, abort)
        synchronized(liveLock) { live.add(entry) }
        return AutoCloseable { synchronized(liveLock) { live.remove(entry) } }
    }

    /** Closes every active or idle connection to [host] across all ports (coupled close). */
    fun closeTunnels(host: String) {
        val key = canonicalAuthHost(host)
        if (key.isEmpty()) return
        val matching = synchronized(liveLock) {
            live.filter { it.host == key }.also { live.removeAll(it.toSet()) }
        }
        matching.forEach { it.closeOnce() }
    }

    /** Closes all tracked connections on proxy shutdown. */
    fun closeAll() {
        val all = synchronized(liveLock) { live.toList().also { live.clear() } }
        all.forEach { it.closeOnce() }
    }

    companion object {
        /** Extracts the leading auth-scheme token (lower-case) from an `Authorization` value. */
        fun authScheme(value: String): String {
            val trimmed = value.trimStart(' ', '\t')
            val end = trimmed.indexOfFirst { it == ' ' || it == '\t' }
            return (if (end < 0) trimmed else trimmed.substring(0, end)).lowercase()
        }

        /** True when an `Authorization` header value uses Basic or Digest (case/whitespace-tolerant). */
        fun isGatedAuthScheme(value: String): Boolean {
            val scheme = authScheme(value)
            return scheme == "basic" || scheme == "digest"
        }

        /**
         * True when a response carries a `WWW-Authenticate` header advertising Basic or Digest
         * (RFC 9110 §11.6.1, handling multiple headers, comma-separated challenges, and quoted params).
         */
        fun hasGatedChallenge(response: HttpHead): Boolean =
            response.all("WWW-Authenticate").any { headerValue ->
                challengeSchemes(headerValue).any { it == "basic" || it == "digest" }
            }

        /**
         * Extracts lower-case auth-scheme tokens from one `WWW-Authenticate` header value.
         * Distinguishes `auth-scheme` from `auth-param` (`name=value`) and ignores quoted strings.
         */
        internal fun challengeSchemes(value: String): List<String> {
            val schemes = ArrayList<String>()
            val n = value.length
            var i = 0
            var expectNewOrParam = true
            var isFirst = true

            fun skipWs() {
                while (i < n && (value[i] == ' ' || value[i] == '\t')) i++
            }

            fun skipQuotedString() {
                // assumes value[i] == '"'
                i++
                while (i < n) {
                    val c = value[i++]
                    if (c == '\\' && i < n) {
                        i++ // escaped char
                    } else if (c == '"') {
                        break
                    }
                }
            }

            while (i < n) {
                skipWs()
                if (i >= n) break
                val c = value[i]
                if (c == ',') {
                    i++
                    expectNewOrParam = true
                    continue
                }
                if (c == '"') {
                    skipQuotedString()
                    expectNewOrParam = false
                    continue
                }
                val start = i
                while (i < n && value[i] != ' ' && value[i] != '\t' && value[i] != ',' && value[i] != '=' && value[i] != '"') {
                    i++
                }
                val token = value.substring(start, i)
                skipWs()
                if (i < n && value[i] == '=') {
                    // auth-param: skip '=' and its value (quoted-string or token)
                    i++
                    skipWs()
                    if (i < n && value[i] == '"') {
                        skipQuotedString()
                    } else {
                        while (i < n && value[i] != ',' && value[i] != ' ' && value[i] != '\t') i++
                    }
                    expectNewOrParam = false
                    isFirst = false
                    continue
                }
                if (token.isNotEmpty() && (isFirst || expectNewOrParam)) {
                    schemes += token.lowercase()
                }
                expectNewOrParam = false
                isFirst = false
            }
            return schemes
        }
    }
}
