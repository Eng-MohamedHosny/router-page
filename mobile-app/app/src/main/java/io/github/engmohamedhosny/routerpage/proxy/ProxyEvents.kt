package io.github.engmohamedhosny.routerpage.proxy

import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** A request the proxy refused or could not complete. [host] is normalised (see [normalizeHost]). */
data class ProxyFailure(val host: String, val port: Int, val error: ProxyError, val detail: String)

/** What a successful router-side TLS handshake negotiated, for diagnostics and the TOFU pin. */
class UpstreamTlsInfo(
    val host: String,
    val address: InetAddress,
    val port: Int,
    val rung: Int,
    val version: String,
    val cipherSuite: String,
    val secureRenegotiation: Boolean,
    /** The router's leaf exactly as sent; not verified. */
    val certificateDer: ByteArray?,
) {
    val certificateSha256: ByteArray?
        get() = certificateDer?.let { MessageDigest.getInstance("SHA-256").digest(it) }
}

/** Called on proxy threads: implementations must be quick and thread-safe. */
interface ProxyListener {
    fun onUpstreamTls(info: UpstreamTlsInfo) {}

    fun onFailure(failure: ProxyFailure) {}

    fun onShortBody(host: String, port: Int, expected: Long, got: Long) {}

    companion object {
        val NONE: ProxyListener = object : ProxyListener {}
    }
}

/**
 * The last failure per `host:port`. Chromium hides the response to a failed `CONNECT` from the app
 * (it only reports a tunnel error), so the UI has to ask the proxy what happened.
 */
internal class FailureLog(private val listener: ProxyListener, private val log: (String) -> Unit) {
    private val last = ConcurrentHashMap<Authority, ProxyFailure>()

    fun failed(authority: Authority, error: ProxyError, detail: String) {
        val key = key(authority.host, authority.port)
        val failure = ProxyFailure(key.host, key.port, error, detail)
        // A page can name any number of hosts: keep the map small.
        if (last.size >= MAX_ENTRIES) last.clear()
        last[key] = failure
        log("$authority failed: ${error.code} ($detail)")
        listener.onFailure(failure)
    }

    fun succeeded(authority: Authority) {
        last.remove(key(authority.host, authority.port))
    }

    fun last(host: String, port: Int): ProxyFailure? = last[key(host, port)]

    private fun key(host: String, port: Int) = Authority(normalizeHost(host), port)

    private companion object {
        const val MAX_ENTRIES = 256
    }
}
