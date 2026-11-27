package io.github.engmohamedhosny.routerpage.web

/**
 * Maps proxy `X-RouterPage-Error` response headers and WebView main-frame load errors to a stable
 * error code + one-line English explanation. Full designed error screens arrive in M2.
 */
data class RouterError(
    val code: String,
    val explanation: String,
) {
    companion object {
        const val HEADER_NAME = "X-RouterPage-Error"

        // WebViewClient.ERROR_* numeric constants, kept here so this file stays pure JVM Kotlin.
        private const val ERROR_HOST_LOOKUP = -2
        private const val ERROR_PROXY_AUTHENTICATION = -5
        private const val ERROR_CONNECT = -6
        private const val ERROR_IO = -7
        private const val ERROR_TIMEOUT = -8
        private const val ERROR_REDIRECT_LOOP = -9
        private const val ERROR_UNSUPPORTED_SCHEME = -10
        private const val ERROR_FAILED_SSL_HANDSHAKE = -11
        private const val ERROR_BAD_URL = -12

        private val PROXY_EXPLANATIONS = mapOf(
            "out-of-scope" to "This address is outside your local network and cannot be opened here.",
            "dns" to "Could not resolve the router hostname on your local network.",
            "unreachable" to "The router could not be reached. Check the address and Wi-Fi connection.",
            "timeout" to "The router took too long to respond.",
            "tls-handshake" to "Could not complete a secure TLS connection with the router.",
            "pin-mismatch" to "The router's certificate changed unexpectedly during sign-in.",
            "vpn-lockdown" to "Your VPN is blocking access to the local network.",
            "no-lan-network" to "No Wi-Fi or Ethernet connection is available to reach the router.",
        )

        /**
         * Reads `X-RouterPage-Error` (case-insensitively) from HTTP response headers. Returns
         * `null` when the header is absent or blank (e.g. a normal router 401/404 page).
         */
        fun fromProxyHeaders(headers: Map<String, String>?): RouterError? {
            if (headers.isNullOrEmpty()) return null
            val raw = headers.entries.firstOrNull { it.key.equals(HEADER_NAME, ignoreCase = true) }?.value
            return fromProxyCode(raw)
        }

        fun fromProxyCode(rawCode: String?): RouterError? {
            val code = rawCode?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            val explanation = PROXY_EXPLANATIONS[code]
                ?: "The local proxy could not complete the request ($code)."
            return RouterError(code = code, explanation = explanation)
        }

        fun fromWebViewError(errorCode: Int): RouterError = when (errorCode) {
            ERROR_HOST_LOOKUP -> RouterError("dns", PROXY_EXPLANATIONS.getValue("dns"))
            ERROR_CONNECT -> RouterError("unreachable", PROXY_EXPLANATIONS.getValue("unreachable"))
            ERROR_TIMEOUT -> RouterError("timeout", PROXY_EXPLANATIONS.getValue("timeout"))
            ERROR_FAILED_SSL_HANDSHAKE -> RouterError("tls-handshake", PROXY_EXPLANATIONS.getValue("tls-handshake"))
            ERROR_PROXY_AUTHENTICATION -> RouterError("proxy-auth", "Local proxy authentication failed.")
            ERROR_UNSUPPORTED_SCHEME -> RouterError("out-of-scope", PROXY_EXPLANATIONS.getValue("out-of-scope"))
            ERROR_BAD_URL -> RouterError("bad-url", "The router address is not a valid URL.")
            ERROR_REDIRECT_LOOP -> RouterError("redirect-loop", "The router redirected too many times.")
            ERROR_IO -> RouterError("io-error", "Network error while reading from the router.")
            else -> RouterError("webview-error-$errorCode", "Could not load the router page.")
        }
    }
}
