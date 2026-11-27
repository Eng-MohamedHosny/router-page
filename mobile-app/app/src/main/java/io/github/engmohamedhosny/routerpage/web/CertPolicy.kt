package io.github.engmohamedhosny.routerpage.web

import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import java.security.MessageDigest

/**
 * `onReceivedSslError` may proceed ONLY for a certificate this process minted for that very host
 * (plan §3.6). Chromium never trusts our CA, so every https router page passes through here.
 */
object CertPolicy {

    /** Byte equality against the minted leaf; anything missing means no. */
    fun matches(host: String?, certificateDer: ByteArray?, mintedDer: (String) -> ByteArray?): Boolean {
        if (host.isNullOrEmpty() || certificateDer == null) return false
        val expected = mintedDer(host) ?: return false
        return MessageDigest.isEqual(expected, certificateDer)
    }

    /** The DER of the certificate in an SslError, null-safe on every supported API level. */
    fun derOf(error: SslError): ByteArray? {
        val certificate = error.certificate ?: return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                certificate.x509Certificate?.encoded
            } else {
                SslCertificate.saveState(certificate)?.getByteArray("x509-certificate")
            }
        } catch (_: Exception) {
            null
        }
    }
}
