package io.github.engmohamedhosny.routerpage.proxy

import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * The per-launch proxy credential and its realm (plan §3.2). Deliberately not a data class, so no
 * generated toString() can ever put the password into a log.
 */
class ProxyCredentials(val realm: String, val username: String, val password: String) {

    @OptIn(ExperimentalEncodingApi::class)
    private val expected: ByteArray =
        ("Basic " + Base64.Default.encode("$username:$password".toByteArray(Charsets.ISO_8859_1)))
            .toByteArray(Charsets.ISO_8859_1)

    /** Constant-time check of a `Proxy-Authorization` header value. */
    fun accepts(header: String?): Boolean =
        header != null && MessageDigest.isEqual(header.toByteArray(Charsets.ISO_8859_1), expected)

    override fun toString(): String = "ProxyCredentials(redacted)"

    companion object {
        fun random(random: SecureRandom = SecureRandom()): ProxyCredentials {
            fun hex(bytes: Int) = ByteArray(bytes).also(random::nextBytes).joinToString("") { "%02x".format(it) }
            return ProxyCredentials(realm = "RouterPage-${hex(16)}", username = "rp", password = hex(32))
        }
    }
}
