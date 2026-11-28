package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.proxy.ProxyListener
import io.github.engmohamedhosny.routerpage.proxy.UpstreamTlsInfo
import io.github.engmohamedhosny.routerpage.proxy.normalizeHost
import io.github.engmohamedhosny.routerpage.signin.UpstreamCertStore
import java.util.concurrent.ConcurrentHashMap

/** The latest truncated plain-HTTP body seen from a router, for Diagnostics. */
data class ShortBodyInfo(val expected: Long, val got: Long)

/**
 * What the proxy negotiated with each router, per (host, port): the certificate for the sign-in
 * policy and pin, the handshake's facts for the TLS badge and Diagnostics, and any short plain-HTTP
 * body observed from the router. Written on proxy threads, read anywhere.
 */
class UpstreamTlsRecords : ProxyListener {
    val certs = UpstreamCertStore()
    private val latest = ConcurrentHashMap<Pair<String, Int>, UpstreamTlsInfo>()
    private val shortBodies = ConcurrentHashMap<Pair<String, Int>, ShortBodyInfo>()

    override fun onUpstreamTls(info: UpstreamTlsInfo) {
        val ip = info.address.hostAddress ?: return
        certs.record(info.host, ip, info.port, info.certificateSha256)
        // a page can name any number of hosts: keep the map small
        if (latest.size >= MAX_ENTRIES) latest.clear()
        latest[normalizeHost(info.host) to info.port] = info
    }

    override fun onShortBody(host: String, port: Int, expected: Long, got: Long) {
        if (shortBodies.size >= MAX_ENTRIES) shortBodies.clear()
        shortBodies[normalizeHost(host) to port] = ShortBodyInfo(expected = expected, got = got)
    }

    /** The last successful handshake with `host:port`, or null when there was none. */
    fun lookup(host: String, port: Int): UpstreamTlsInfo? = latest[normalizeHost(host) to port]

    /** The last short HTTP body from `host:port`, or null when none was observed. */
    fun lookupShortBody(host: String, port: Int): ShortBodyInfo? = shortBodies[normalizeHost(host) to port]

    private companion object {
        const val MAX_ENTRIES = 256
    }
}
