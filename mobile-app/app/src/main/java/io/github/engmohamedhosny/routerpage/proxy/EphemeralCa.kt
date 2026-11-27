package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

class MintedLeaf(val host: String, val certificate: X509Certificate, val der: ByteArray)

/**
 * A fresh in-memory certificate authority per process (plan §3.6). Never written to disk, never
 * installed. It mints one EC P-256 leaf per host for the loopback side of the MITM, and remembers
 * which DER it gave out so that onReceivedSslError can accept exactly those and nothing else.
 *
 * X.509 is built with bcpkix; signing and key generation use the platform's providers.
 */
class EphemeralCa(private val now: () -> Long = System::currentTimeMillis) {

    private val random = SecureRandom()
    private val caKeys: KeyPair = generateEcKey()

    /** One key pair shared by all leaves: they only live as long as this process. */
    private val leafKeys: KeyPair = generateEcKey()
    val leafPrivateKey: PrivateKey get() = leafKeys.private

    private val caName: X500Name =
        X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, "Router Page ephemeral CA ${serial().toString(16).take(8)}").build()

    val caCertificate: X509Certificate = build(
        subject = caName,
        subjectKey = caKeys,
        extensions = { builder, utils ->
            builder.addExtension(Extension.basicConstraints, true, BasicConstraints(0))
            builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
            builder.addExtension(Extension.subjectKeyIdentifier, false, utils.createSubjectKeyIdentifier(caKeys.public))
        },
    )

    private val leaves = ConcurrentHashMap<String, MintedLeaf>()

    /** The leaf for [host], minted on first use. SAN is always set (IP or DNS). */
    fun leafFor(host: String): MintedLeaf {
        val key = normalizeHost(host)
        leaves[key]?.let { return it }
        return synchronized(this) { leaves[key] ?: mint(key).also { leaves[key] = it } }
    }

    /** DER of the leaf this process minted for [host], or null if it never minted one. */
    fun mintedDer(host: String): ByteArray? = leaves[normalizeHost(host)]?.der?.copyOf()

    private fun mint(host: String): MintedLeaf {
        val san = if (isIpLiteral(host)) {
            GeneralName(GeneralName.iPAddress, host.substringBefore('%'))
        } else {
            GeneralName(GeneralName.dNSName, host)
        }
        val certificate = build(
            subject = X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, host.take(64)).build(),
            subjectKey = leafKeys,
            extensions = { builder, utils ->
                builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
                builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature))
                builder.addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
                builder.addExtension(Extension.subjectAlternativeName, false, GeneralNames(san))
                builder.addExtension(Extension.authorityKeyIdentifier, false, utils.createAuthorityKeyIdentifier(caKeys.public))
                builder.addExtension(Extension.subjectKeyIdentifier, false, utils.createSubjectKeyIdentifier(leafKeys.public))
            },
        )
        return MintedLeaf(host, certificate, certificate.encoded)
    }

    private fun build(
        subject: X500Name,
        subjectKey: KeyPair,
        extensions: (JcaX509v3CertificateBuilder, JcaX509ExtensionUtils) -> Unit,
    ): X509Certificate {
        val time = now()
        val builder = JcaX509v3CertificateBuilder(
            caName,
            serial(),
            Date(time - BACKDATE_MS),
            Date(time + LIFETIME_MS),
            subject,
            subjectKey.public,
        )
        extensions(builder, JcaX509ExtensionUtils())
        val holder = builder.build(JcaContentSignerBuilder("SHA256withECDSA").build(caKeys.private))
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(holder.encoded)) as X509Certificate
    }

    private fun serial(): BigInteger = BigInteger(127, random).add(BigInteger.ONE)

    private fun generateEcKey(): KeyPair = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"), random)
        generateKeyPair()
    }

    private companion object {
        // Generous backdating: phones next to old routers often have wrong clocks.
        const val BACKDATE_MS = 24L * 60 * 60 * 1000
        const val LIFETIME_MS = 30L * 24 * 60 * 60 * 1000
    }
}
