package io.github.engmohamedhosny.routerpage.web

/**
 * Fast, zero-DNS pre-filter for `WebViewClient.shouldInterceptRequest` (plan §3.1).
 *
 * Rejects non-http(s) schemes and PUBLIC IP literals (IPv4, IPv6, and IPv4-mapped IPv6) immediately
 * with a synthetic 403. Hostnames and non-public IP literals pass through to the in-app proxy,
 * which is the single authority for DNS resolution and scope enforcement.
 */
object RequestPreFilter {

    sealed interface Decision {
        data object Pass : Decision
        data class Block(val reason: String) : Decision
    }

    fun evaluate(scheme: String?, host: String?): Decision {
        val s = scheme?.lowercase()
        if (s != "http" && s != "https") return Decision.Block("scheme")
        if (host.isNullOrBlank()) return Decision.Block("empty-host")
        val ipClass = IpLiteralClassifier.parseIpLiteral(host)
        if (ipClass == IpLiteralClassifier.IpClass.PUBLIC) return Decision.Block("public-ip")
        return Decision.Pass
    }
}
