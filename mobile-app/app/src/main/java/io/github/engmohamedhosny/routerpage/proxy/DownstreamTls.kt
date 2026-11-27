package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.Certificate
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DefaultTlsServer
import org.bouncycastle.tls.HashAlgorithm
import org.bouncycastle.tls.NamedGroup
import org.bouncycastle.tls.ProtocolName
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.SignatureAlgorithm
import org.bouncycastle.tls.SignatureAndHashAlgorithm
import org.bouncycastle.tls.TlsCredentialedSigner
import org.bouncycastle.tls.TlsServerProtocol
import org.bouncycastle.tls.crypto.TlsCertificate
import org.bouncycastle.tls.crypto.TlsCryptoParameters
import org.bouncycastle.tls.crypto.impl.jcajce.JcaDefaultTlsCredentialedSigner
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCertificate
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCrypto
import java.io.InputStream
import java.io.OutputStream
import java.util.Vector

/**
 * The loopback side of the MITM: WebView ↔ proxy (plan §3.3 and §16.1). bctls in blocking mode,
 * TLS 1.2 only, one ECDHE-ECDSA-AES128-GCM suite, an EC P-256 leaf, ALPN `http/1.1` only.
 * Renegotiation is off (bctls' default policy is DENY).
 */
class DownstreamTlsServer(
    private val jca: JcaTlsCrypto,
    private val leaf: MintedLeaf,
    private val ca: EphemeralCa,
) : DefaultTlsServer(jca) {

    override fun getSupportedVersions(): Array<ProtocolVersion> = arrayOf(ProtocolVersion.TLSv12)

    override fun getSupportedCipherSuites(): IntArray =
        intArrayOf(CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256)

    /**
     * P-256 only: X25519 does not exist on every API level we support. bctls' default selection
     * takes the client's first group (Chromium offers X25519 first) without asking the crypto
     * provider, which fails the handshake on API 24, so the choice is made here.
     */
    override fun selectECDH(minimumCurveBits: Int): Int {
        val offered = context.securityParametersHandshake.clientSupportedGroups
        return if (offered == null || NamedGroup.secp256r1 in offered) NamedGroup.secp256r1 else -1
    }

    override fun getProtocolNames(): Vector<ProtocolName> = Vector<ProtocolName>().apply { add(ProtocolName.HTTP_1_1) }

    override fun getECDSASignerCredentials(): TlsCredentialedSigner = JcaDefaultTlsCredentialedSigner(
        TlsCryptoParameters(context),
        jca,
        ca.leafPrivateKey,
        Certificate(
            arrayOf<TlsCertificate>(
                JcaTlsCertificate(jca, leaf.certificate),
                JcaTlsCertificate(jca, ca.caCertificate),
            ),
        ),
        SignatureAndHashAlgorithm.getInstance(HashAlgorithm.sha256, SignatureAlgorithm.ecdsa),
    )
}

class DownstreamTlsProtocol(input: InputStream, output: OutputStream) : TlsServerProtocol(input, output) {
    /**
     * Sends close_notify without tearing the connection down. Only the thread that writes to this
     * protocol may call it; the socket itself is closed by the pipe (plan §16.1).
     */
    fun sendCloseNotify() = raiseAlertWarning(AlertDescription.close_notify, "upstream finished")
}
