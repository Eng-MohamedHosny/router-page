package io.github.engmohamedhosny.routerpage.mock

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.tls.Certificate
import org.bouncycastle.tls.DefaultTlsServer
import org.bouncycastle.tls.ExtensionType
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.TlsCredentialedDecryptor
import org.bouncycastle.tls.crypto.TlsCertificate
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCertificate
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCrypto
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCryptoProvider
import org.bouncycastle.tls.crypto.impl.jcajce.JceDefaultTlsCredentialedDecryptor
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Hashtable
import java.util.Locale
import java.util.TimeZone

/** An expired, self-signed RSA certificate like the HG531's (CN=mediarouter.home). */
class MockCert(val certificate: X509Certificate, val privateKey: PrivateKey) {
    companion object {
        fun expired(): MockCert {
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            fun day(text: String): Date =
                SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(text)!!
            val name = X500Name("CN=mediarouter.home")
            val holder = JcaX509v3CertificateBuilder(
                name, BigInteger.ONE, day("2020-01-01"), day("2026-07-09"), name, keys.public,
            ).build(JcaContentSignerBuilder("SHA256withRSA").build(keys.private))
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(holder.encoded)) as X509Certificate
            return MockCert(certificate, keys.private)
        }
    }
}

/** Swallows renegotiation_info, so the ServerHello has none: the HG531 predates RFC 5746. */
private class NoRenegotiationInfo : Hashtable<Any, Any>() {
    override fun put(key: Any, value: Any): Any? =
        if (key == ExtensionType.renegotiation_info) null else super.put(key, value)
}

/**
 * A legacy router's TLS stack: TLS 1.0 only, one RSA key exchange suite, no RFC 5746, no
 * extended master secret, no close_notify requirement.
 */
class LegacyRouterTlsServer(
    private val jca: JcaTlsCrypto,
    private val cert: MockCert,
    private val cipherSuite: Int,
) : DefaultTlsServer(jca) {
    override fun getSupportedVersions(): Array<ProtocolVersion> = arrayOf(ProtocolVersion.TLSv10)

    override fun getSupportedCipherSuites(): IntArray = intArrayOf(cipherSuite)

    @Suppress("UNCHECKED_CAST")
    override fun getServerExtensions(): Hashtable<Any, Any> = NoRenegotiationInfo()

    override fun notifySecureRenegotiation(secureRenegotiation: Boolean) = Unit

    override fun shouldUseExtendedMasterSecret(): Boolean = false

    override fun requiresCloseNotify(): Boolean = false

    override fun getRSAEncryptionCredentials(): TlsCredentialedDecryptor = JceDefaultTlsCredentialedDecryptor(
        jca,
        Certificate(arrayOf<TlsCertificate>(JcaTlsCertificate(jca, cert.certificate))),
        cert.privateKey,
    )

    companion object {
        fun crypto(): JcaTlsCrypto = JcaTlsCryptoProvider().create(SecureRandom())
    }
}

/** What the blackhole front can see in a ClientHello without terminating TLS. */
data class ClientHelloInfo(val legacyVersion: Int, val supportedVersions: List<Int>) {
    val offersTls13: Boolean get() = 0x0304 in supportedVersions

    companion object {
        /** Parses a complete handshake record (header included); null when it is not a ClientHello. */
        fun parse(record: ByteArray): ClientHelloInfo? {
            if (record.size < 44 || record[0] != 0x16.toByte() || record[5] != 0x01.toByte()) return null
            fun u8(at: Int) = record[at].toInt() and 0xff
            fun u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
            var p = 9 // record header (5) + handshake header (4)
            val version = u16(p)
            p += 2 + 32
            p += 1 + u8(p) // session id
            p += 2 + u16(p) // cipher suites
            p += 1 + u8(p) // compression methods
            if (p + 2 > record.size) return ClientHelloInfo(version, emptyList())
            val end = minOf(p + 2 + u16(p), record.size)
            p += 2
            while (p + 4 <= end) {
                val type = u16(p)
                val length = u16(p + 2)
                p += 4
                if (type == 0x002b) {
                    val list = (0 until u8(p) / 2).map { u16(p + 1 + it * 2) }
                    return ClientHelloInfo(version, list)
                }
                p += length
            }
            return ClientHelloInfo(version, emptyList())
        }
    }
}
