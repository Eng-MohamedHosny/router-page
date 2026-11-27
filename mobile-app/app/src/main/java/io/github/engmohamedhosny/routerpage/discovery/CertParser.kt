package io.github.engmohamedhosny.routerpage.discovery

import org.bouncycastle.asn1.x509.Certificate as BcCertificate
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Parses a router's raw leaf DER certificate into a [CertSummary] without ever verifying trust
 * (routers use expired self-signed certificates). Falls back to Bouncy Castle's ASN.1 parser when
 * the platform [CertificateFactory] rejects a quirky legacy cert.
 */
object CertParser {

    fun parse(der: ByteArray, nowMillis: Long = System.currentTimeMillis()): CertSummary? {
        if (der.isEmpty()) return null
        val sha256Hex = sha256Hex(der)
        return parseWithJca(der, sha256Hex, nowMillis)
            ?: parseWithBc(der, sha256Hex, nowMillis)
    }

    private fun parseWithJca(der: ByteArray, sha256Hex: String, nowMillis: Long): CertSummary? = runCatching {
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        val subject = cert.subjectX500Principal.name
        val issuer = cert.issuerX500Principal.name
        val notBefore = cert.notBefore.time
        val notAfter = cert.notAfter.time
        CertSummary(
            subject = subject,
            issuer = issuer,
            notBeforeMillis = notBefore,
            notAfterMillis = notAfter,
            sha256Hex = sha256Hex,
            isExpired = nowMillis > notAfter,
            isNotYetValid = nowMillis < notBefore,
            isSelfSigned = cert.issuerX500Principal == cert.subjectX500Principal,
        )
    }.getOrNull()

    private fun parseWithBc(der: ByteArray, sha256Hex: String, nowMillis: Long): CertSummary? = runCatching {
        val cert = BcCertificate.getInstance(der)
        val subject = cert.subject.toString()
        val issuer = cert.issuer.toString()
        val notBefore = cert.startDate.date.time
        val notAfter = cert.endDate.date.time
        CertSummary(
            subject = subject,
            issuer = issuer,
            notBeforeMillis = notBefore,
            notAfterMillis = notAfter,
            sha256Hex = sha256Hex,
            isExpired = nowMillis > notAfter,
            isNotYetValid = nowMillis < notBefore,
            isSelfSigned = cert.issuer == cert.subject,
        )
    }.getOrNull()

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xff
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0f]
        }
        return String(chars)
    }
}
