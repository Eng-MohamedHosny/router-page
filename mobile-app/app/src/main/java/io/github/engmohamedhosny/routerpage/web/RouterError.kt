package io.github.engmohamedhosny.routerpage.web

/**
 * Maps proxy `X-RouterPage-Error` response headers, proxy `errorFor(host, port)` failure lookups,
 * and WebView main-frame load errors to a stable error code + one-line English explanation. Full
 * designed error screens arrive in M2.
 */
data class RouterError(
    val code: String,
    val explanation: String,
    val netError: String? = null,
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

        // Extract only the symbolic Chromium net error name (never host, IP, path, or freeform text).
        private val NET_ERROR_NAME = Regex("""\b(?:net::)?(ERR_[A-Z0-9_]+)\b""")

        // Map Chromium net error names (from WebResourceError.description) rather than numeric
        // codes: Android collapses these under coarse WebViewClient.ERROR_* buckets such as ERROR_IO.
        private val NET_ERROR_CODES = mapOf(
            "net::ERR_CONTENT_LENGTH_MISMATCH" to "bad-response",
            "net::ERR_INCOMPLETE_CHUNKED_ENCODING" to "bad-response",
            "net::ERR_INVALID_CHUNKED_ENCODING" to "bad-response",
            "net::ERR_INVALID_HTTP_RESPONSE" to "bad-response",
            "net::ERR_INVALID_RESPONSE" to "bad-response",
            "net::ERR_EMPTY_RESPONSE" to "bad-response",
            "net::ERR_RESPONSE_HEADERS_TRUNCATED" to "bad-response",
            "net::ERR_RESPONSE_HEADERS_TOO_BIG" to "bad-response",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_LENGTH" to "bad-response",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION" to "bad-response",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_LOCATION" to "bad-response",
            "net::ERR_CONTENT_DECODING_FAILED" to "bad-response",
        )

        private val PROXY_EXPLANATIONS = mapOf(
            "out-of-scope" to "This address is outside your local network and cannot be opened here.",
            "dns" to "Could not resolve the router hostname on your local network.",
            "unreachable" to "The router could not be reached. Check the address and Wi-Fi connection.",
            "timeout" to "The router took too long to respond.",
            "tls-handshake" to "Could not complete a secure TLS connection with the router.",
            "pin-mismatch" to "The router's certificate changed unexpectedly during sign-in.",
            "vpn-lockdown" to "Your VPN is blocking access to the local network.",
            "no-lan-network" to "No Wi-Fi or Ethernet connection is available to reach the router.",
            "bad-response" to "The router sent a malformed response that could not be safely read.",
        )

        /** Extracts a sanitized symbolic Chromium error (`net::ERR_...`), or null when none matches. */
        fun normalizeNetError(description: CharSequence?): String? {
            val match = description?.let { NET_ERROR_NAME.find(it) } ?: return null
            return "net::${match.groupValues[1]}"
        }

        /** Default port when `Uri.port` is unspecified (`-1`). */
        fun effectivePort(scheme: String?, port: Int): Int {
            if (port in 1..65535) return port
            return if (scheme.equals("https", ignoreCase = true)) 443 else 80
        }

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

        /**
         * Resolves a main-frame `onReceivedHttpError`: prefers the `X-RouterPage-Error` response
         * header, falling back to [fallbackCode] (from the proxy's `errorFor(host, port)` lookup)
         * when the header is absent. Returns `null` when neither is present so ordinary router
         * 401/404 pages remain visible.
         */
        fun resolveMainFrameHttpError(headers: Map<String, String>?, fallbackCode: () -> String?): RouterError? =
            fromProxyHeaders(headers) ?: fromProxyCode(fallbackCode())

        /**
         * Resolves a main-frame `onReceivedError`: prefers [fallbackCode] from the proxy's
         * `errorFor(host, port)` lookup (because Chromium strips headers from failed `CONNECT`
         * responses and reports them only as tunnel errors), falling back to WebView's error name
         * ([description]) and then its coarse error code.
         */
        fun resolveMainFrameLoadError(
            errorCode: Int,
            description: CharSequence? = null,
            fallbackCode: () -> String?,
        ): RouterError {
            val netError = normalizeNetError(description)
            val base = fromProxyCode(fallbackCode()) ?: fromWebViewError(errorCode, netError)
            return if (netError != null && base.netError == null) base.copy(netError = netError) else base
        }

        fun fromWebViewError(errorCode: Int, description: CharSequence? = null): RouterError {
            val netError = normalizeNetError(description)
            val mappedByName = netError?.let { NET_ERROR_CODES[it] }
            if (mappedByName != null) {
                return RouterError(
                    code = mappedByName,
                    explanation = PROXY_EXPLANATIONS.getValue(mappedByName),
                    netError = netError,
                )
            }
            val base = when (errorCode) {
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
            return if (netError != null) base.copy(netError = netError) else base
        }
    }
}
