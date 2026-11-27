package io.github.engmohamedhosny.routerpage.proxy

import java.net.InetAddress
import java.security.MessageDigest

/**
 * The in-flight certificate pin of auto sign-in (plan §3.4). While armed for a router's
 * `(ip, port)`, only an upstream presenting exactly that certificate may be used, so credentials
 * cannot go to a device that showed up with another one.
 *
 * Arming also cuts the connections to that `(ip, port)` that are already open and do not match:
 * Chromium reuses tunnels, and an old one must not carry the credentials either. Plaintext
 * connections to a pinned port never match.
 */
class SignInPin {

    private data class Target(val address: InetAddress, val port: Int)

    private class Live(val target: Target, val sha256: ByteArray?, val abort: () -> Unit)

    private val pins = HashMap<Target, ByteArray>()
    private val live = HashSet<Live>()

    /**
     * @param ip an IP literal, the address the proxy dials (see [UpstreamTlsInfo.address]).
     * @param expectedCertSha256 SHA-256 of the router's certificate DER (32 bytes).
     * @throws IllegalArgumentException for a host name or a wrong hash length.
     */
    fun arm(ip: String, port: Int, expectedCertSha256: ByteArray) {
        require(expectedCertSha256.size == SHA256_BYTES) { "not a SHA-256" }
        val target = Target(parse(ip), port)
        val expected = expectedCertSha256.copyOf()
        val stale = synchronized(this) {
            pins[target] = expected
            live.filter { it.target == target && !matches(expected, it.sha256) }.also { live.removeAll(it.toSet()) }
        }
        stale.forEach { it.abort() }
    }

    fun disarm(ip: String, port: Int) {
        val target = Target(parse(ip), port)
        synchronized(this) { pins.remove(target) }
    }

    fun disarmAll() {
        synchronized(this) { pins.clear() }
    }

    /**
     * Admits an upstream connection that is about to carry data.
     *
     * @param certificateDer the router's certificate, or null for a plaintext connection.
     * @param abort closes the connection if a later [arm] disagrees with it.
     * @return a handle to close when the connection ends, or null when the pin refuses it.
     */
    internal fun admit(address: InetAddress, port: Int, certificateDer: ByteArray?, abort: () -> Unit): AutoCloseable? {
        val sha256 = certificateDer?.let { MessageDigest.getInstance("SHA-256").digest(it) }
        val entry = Live(Target(address, port), sha256, abort)
        synchronized(this) {
            val expected = pins[entry.target]
            if (expected != null && !matches(expected, sha256)) return null
            live.add(entry)
        }
        return AutoCloseable { synchronized(this) { live.remove(entry) } }
    }

    private fun matches(expected: ByteArray, actual: ByteArray?): Boolean =
        actual != null && MessageDigest.isEqual(expected, actual)

    /** Literals only: a name here would mean a DNS lookup outside the bound network. */
    private fun parse(ip: String): InetAddress = requireNotNull(parseIpLiteral(ip)) { "not an IP literal" }

    private companion object {
        const val SHA256_BYTES = 32
    }
}
