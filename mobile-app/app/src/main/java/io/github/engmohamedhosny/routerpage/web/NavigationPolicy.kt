package io.github.engmohamedhosny.routerpage.web

/**
 * Navigation policy for `WebViewClient.shouldOverrideUrlLoading` (plan §5).
 *
 * - Non-http(s) schemes (`intent:`, `file:`, `content:`, `javascript:`, `android-app:`, etc.) are
 *   always blocked.
 * - Private/local http(s) targets and same-host navigations stay inside the WebView (the proxy is
 *   still the final authority).
 * - Public main-frame http(s) links are handed to the UI (`ExternalLink`) so the user can confirm
 *   before launching an external `ACTION_VIEW` browser Intent. Public subframe navigations are
 *   silently blocked.
 */
object NavigationPolicy {

    sealed interface Decision {
        /** Let the WebView proceed with the navigation (proxy still enforces LAN scope). */
        data object Allow : Decision

        /** Intercept the navigation and prompt the user to open it in the system browser. */
        data object ExternalLink : Decision

        /** Intercept and silently block the navigation. */
        data class Block(val reason: String) : Decision
    }

    fun evaluate(
        scheme: String?,
        host: String?,
        isMainFrame: Boolean,
        currentHost: String? = null,
    ): Decision {
        val s = scheme?.lowercase()
        if (s != "http" && s != "https") return Decision.Block("scheme")
        if (host.isNullOrBlank()) return Decision.Block("empty-host")

        val ipClass = IpLiteralClassifier.parseIpLiteral(host)
        if (ipClass != null) {
            return if (ipClass == IpLiteralClassifier.IpClass.PUBLIC) {
                if (isMainFrame) Decision.ExternalLink else Decision.Block("public-subframe")
            } else {
                // Private, loopback, link-local, and reserved IPs go to the proxy (never Chrome).
                Decision.Allow
            }
        }

        val normalized = IpLiteralClassifier.normalizeHost(host)
        val normalizedCurrent = currentHost?.let(IpLiteralClassifier::normalizeHost)
        if (!normalizedCurrent.isNullOrEmpty() && normalized == normalizedCurrent) {
            return Decision.Allow
        }
        if (IpLiteralClassifier.isLocalHostname(normalized)) {
            return Decision.Allow
        }
        return if (isMainFrame) Decision.ExternalLink else Decision.Block("public-subframe")
    }
}
