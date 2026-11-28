package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.proxy.ProxyListener
import io.github.engmohamedhosny.routerpage.proxy.UpstreamTlsInfo
import io.github.engmohamedhosny.routerpage.proxy.normalizeHost
import io.github.engmohamedhosny.routerpage.signin.UpstreamCertStore
import java.util.concurrent.ConcurrentHashMap

/**
 * What the proxy negotiated with each router, per (host, port): the certificate for the sign-in
 * policy and pin, and the handshake's facts for the TLS badge and Diagnostics. Written on proxy
 * threads, read anywhere.
 */
class UpstreamTlsRecords : ProxyListener {
    val certs = UpstreamCertStore()
    private val latest = ConcurrentHashMap<Pair<String, Int>, UpstreamTlsInfo>()

    override fun onUpstreamTls(info: UpstreamTlsInfo) {
        val ip = info.address.hostAddress ?: return
        certs.record(info.host, ip, info.port, info.certificateSha256)
        // a page can name any number of hosts: keep the map small
        if (latest.size >= MAX_ENTRIES) latest.clear()
        latest[normalizeHost(info.host) to info.port] = info
    }

    /** The last successful handshake with `host:port`, or null when there was none. */
    fun lookup(host: String, port: Int): UpstreamTlsInfo? = latest[normalizeHost(host) to port]

    private companion object {
        const val MAX_ENTRIES = 256
    }
}
