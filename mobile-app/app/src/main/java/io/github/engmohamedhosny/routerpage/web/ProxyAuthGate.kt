package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.proxy.ProxyCredentials
import java.util.concurrent.atomic.AtomicInteger

/**
 * Decides what an `onReceivedHttpAuthRequest` gets (plan §3.2). The callback carries no "is proxy"
 * flag, so the proxy's challenge is recognised by host `127.0.0.1` (exactly: WebView appends no
 * port) AND the secret per-launch realm. Anything else is a router asking, and never receives the
 * proxy credential.
 *
 * WebSockets never raise this callback: ws/wss through the proxy relies on the credential WebView
 * cached from the page's own earlier request.
 */
class ProxyAuthGate(
    private val credentials: ProxyCredentials,
    private val maxConsecutive: Int = 3,
) {
    sealed interface Decision {
        class Supply(val username: String, val password: String) : Decision

        /** The proxy's challenge keeps coming back: stop, or Chromium loops. */
        data object GiveUp : Decision

        data object NotProxy : Decision
    }

    /** Fault injection for the M0 gate; only debug builds ever set these. */
    @Volatile var faultWrongRealm = false
    @Volatile var faultWrongPassword = false

    private val consecutive = AtomicInteger()

    fun isProxyHost(host: String?): Boolean = host == PROXY_HOST

    fun onChallenge(host: String?, realm: String?): Decision {
        val expected = if (faultWrongRealm) credentials.realm + "-wrong" else credentials.realm
        if (!isProxyHost(host) || realm != expected) return Decision.NotProxy
        if (consecutive.incrementAndGet() > maxConsecutive) return Decision.GiveUp
        val password = if (faultWrongPassword) "wrong" else credentials.password
        return Decision.Supply(credentials.username, password)
    }

    /** The proxy accepted a credential, so earlier challenges were not part of a loop. */
    fun onAuthenticated() {
        consecutive.set(0)
    }

    private companion object {
        const val PROXY_HOST = "127.0.0.1"
    }
}
