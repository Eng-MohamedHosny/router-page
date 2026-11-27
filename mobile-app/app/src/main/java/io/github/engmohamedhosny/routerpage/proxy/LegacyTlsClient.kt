package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DefaultTlsClient
import org.bouncycastle.tls.NameType
import org.bouncycastle.tls.NamedGroup
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.ServerName
import org.bouncycastle.tls.TlsAuthentication
import org.bouncycastle.tls.CertificateRequest
import org.bouncycastle.tls.TlsCredentials
import org.bouncycastle.tls.TlsServerCertificate
import org.bouncycastle.tls.TlsUtils
import org.bouncycastle.tls.crypto.TlsCrypto
import java.util.Vector

/** One step of the upstream TLS ladder (plan §3.4, the same as the desktop). */
class Rung(
    val id: Int,
    val label: String,
    /** Highest first, as bctls expects. */
    val versions: Array<ProtocolVersion>,
    val cipherSuites: IntArray,
    val sendSni: Boolean,
) {
    companion object {
        /**
         * What a pre-TLS-1.3 router may pick. Mirrors the desktop's BoringSSL list (no DHE, no
         * RC4), plus 3DES for the oldest boxes.
         */
        private val CLASSIC = intArrayOf(
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA,
            CipherSuite.TLS_RSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA,
            CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA,
            CipherSuite.TLS_RSA_WITH_3DES_EDE_CBC_SHA,
        )

        private val COMPACT = intArrayOf(
            CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA,
            CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA,
            CipherSuite.TLS_RSA_WITH_3DES_EDE_CBC_SHA,
        )

        private val TLS13 = intArrayOf(
            CipherSuite.TLS_AES_128_GCM_SHA256,
            CipherSuite.TLS_AES_256_GCM_SHA384,
            CipherSuite.TLS_CHACHA20_POLY1305_SHA256,
        )

        val ONE = Rung(
            1, "TLS1.0-1.2",
            arrayOf(ProtocolVersion.TLSv12, ProtocolVersion.TLSv11, ProtocolVersion.TLSv10),
            CLASSIC, sendSni = true,
        )
        val TWO = Rung(2, "TLS1.0", arrayOf(ProtocolVersion.TLSv10), CLASSIC, sendSni = true)
        val THREE = Rung(3, "TLS1.0-compact", arrayOf(ProtocolVersion.TLSv10), COMPACT, sendSni = false)
        val FOUR = Rung(
            4, "TLS1.2-1.3",
            arrayOf(ProtocolVersion.TLSv13, ProtocolVersion.TLSv12),
            TLS13 + CLASSIC, sendSni = true,
        )

        fun byId(id: Int): Rung = listOf(ONE, TWO, THREE, FOUR).first { it.id == id }
    }
}

/**
 * The router-facing TLS client. It accepts what current browsers refuse: TLS 1.0/1.1, no RFC 5746
 * renegotiation_info, a missing close_notify, and any certificate (recorded, not verified: the
 * routers use expired self-signed ones). The router is only ever a private LAN address.
 */
class LegacyTlsClient(
    crypto: TlsCrypto,
    private val rung: Rung,
    /** Null for IP literals: they are never sent as SNI. */
    private val sniName: String?,
) : DefaultTlsClient(crypto) {

    /** Null until the ServerHello; false for a router without RFC 5746. */
    var secureRenegotiation: Boolean? = null
        private set
    var negotiatedVersion: ProtocolVersion? = null
        private set
    var negotiatedCipherSuite: Int = 0
        private set

    /** The router's leaf certificate exactly as sent, even if malformed beyond that. */
    var serverCertificateDer: ByteArray? = null
        private set

    override fun getSupportedVersions(): Array<ProtocolVersion> = rung.versions

    override fun getSupportedCipherSuites(): IntArray = TlsUtils.getSupportedCipherSuites(crypto, rung.cipherSuites)

    override fun getSupportedGroups(namedGroupRoles: Vector<*>): Vector<*> {
        val groups = super.getSupportedGroups(namedGroupRoles)
        if (!TlsCryptos.platformHasX25519) {
            groups.removeAll(listOf(NamedGroup.x25519, NamedGroup.x448))
        }
        return groups
    }

    override fun getSNIServerNames(): Vector<ServerName>? {
        if (!rung.sendSni || sniName == null) return null
        return Vector<ServerName>().apply { add(ServerName(NameType.host_name, sniName.toByteArray(Charsets.US_ASCII))) }
    }

    override fun notifyServerVersion(serverVersion: ProtocolVersion) {
        super.notifyServerVersion(serverVersion)
        negotiatedVersion = serverVersion
    }

    override fun notifySelectedCipherSuite(selectedCipherSuite: Int) {
        super.notifySelectedCipherSuite(selectedCipherSuite)
        negotiatedCipherSuite = selectedCipherSuite
    }

    /** The default aborts when the server lacks RFC 5746; the HG531 has none. */
    override fun notifySecureRenegotiation(secureRenegotiation: Boolean) {
        this.secureRenegotiation = secureRenegotiation
    }

    /** Old routers close without close_notify. */
    override fun requiresCloseNotify(): Boolean = false

    override fun getAuthentication(): TlsAuthentication = object : TlsAuthentication {
        override fun notifyServerCertificate(serverCertificate: TlsServerCertificate) {
            val chain = serverCertificate.certificate
            if (chain != null && !chain.isEmpty) serverCertificateDer = chain.getCertificateAt(0).encoded
        }

        override fun getClientCredentials(certificateRequest: CertificateRequest): TlsCredentials? = null
    }
}

fun cipherSuiteName(suite: Int): String = when (suite) {
    CipherSuite.TLS_RSA_WITH_3DES_EDE_CBC_SHA -> "TLS_RSA_WITH_3DES_EDE_CBC_SHA"
    CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA -> "TLS_RSA_WITH_AES_128_CBC_SHA"
    CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA -> "TLS_RSA_WITH_AES_256_CBC_SHA"
    CipherSuite.TLS_RSA_WITH_AES_128_GCM_SHA256 -> "TLS_RSA_WITH_AES_128_GCM_SHA256"
    CipherSuite.TLS_RSA_WITH_AES_256_GCM_SHA384 -> "TLS_RSA_WITH_AES_256_GCM_SHA384"
    CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA -> "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA"
    CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA -> "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA"
    CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA -> "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA"
    CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA -> "TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA"
    CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256 -> "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256"
    CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384 -> "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384"
    CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256 -> "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256"
    CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384 -> "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384"
    CipherSuite.TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256 -> "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256"
    CipherSuite.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256 -> "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256"
    CipherSuite.TLS_AES_128_GCM_SHA256 -> "TLS_AES_128_GCM_SHA256"
    CipherSuite.TLS_AES_256_GCM_SHA384 -> "TLS_AES_256_GCM_SHA384"
    CipherSuite.TLS_CHACHA20_POLY1305_SHA256 -> "TLS_CHACHA20_POLY1305_SHA256"
    else -> "0x%04x".format(suite)
}
