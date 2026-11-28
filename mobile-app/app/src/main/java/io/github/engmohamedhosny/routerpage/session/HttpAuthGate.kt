package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.proxy.canonicalAuthHost

/** The proxy's side of plan §18 (`ProxyServer`). */
interface AuthGatePort {
    fun noteAuthChallenge(host: String)

    fun armAuth(host: String)

    fun disarmAuth(host: String)

    fun closeTunnels(host: String)
}

/**
 * The app's side of the HTTP auth cache gate (plan §18). Chromium keeps Basic and Digest
 * credentials for the life of the process, past any wipe, so the proxy strips them unless the
 * current session armed the host. Process-wide, like the proxy and that cache. Thread-safe.
 */
class HttpAuthGate(private val proxy: AuthGatePort) {

    /** Every host that challenged or was armed: whose credentials Chromium may be holding. */
    private val known = HashSet<String>()

    /** A router asked [host] for a password. Call before answering. */
    fun challenged(host: String) {
        remember(host)
        proxy.noteAuthChallenge(host)
    }

    /** Lets credentials through to [host]. Call BEFORE the answer is given. */
    fun arm(host: String) {
        remember(host)
        proxy.armAuth(host)
    }

    /**
     * Takes the permission back and drops the connections to [host], which would otherwise carry on
     * as they started.
     */
    fun disarm(host: String) {
        if (host.isEmpty()) return
        proxy.disarmAuth(host)
        proxy.closeTunnels(host)
    }

    /** With a wipe of everything. */
    fun disarmAll() {
        val all = synchronized(known) { known.toList() }
        all.forEach(::disarm)
    }

    private fun remember(host: String) {
        val key = canonicalAuthHost(host)
        if (key.isNotEmpty()) synchronized(known) { known.add(key) }
    }
}
