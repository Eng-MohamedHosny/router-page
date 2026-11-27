package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.jcajce.util.DefaultJcaJceHelper
import org.bouncycastle.tls.crypto.impl.TlsAEADCipherImpl
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCrypto
import java.security.SecureRandom

/**
 * [JcaTlsCrypto] on the platform's providers, with one correction for old Android.
 *
 * bctls puts `Cipher.getOutputSize()` into the TLS 1.2 AES-GCM associated data, so it must be the
 * exact plaintext length when decrypting. Android 7.0's provider returns only an upper bound there,
 * and every received GCM record then fails with `BAD_DECRYPT`, on both sides of the proxy. GCM's
 * sizes are fixed by definition, so they are computed here.
 */
class PlatformTlsCrypto(random: SecureRandom) : JcaTlsCrypto(DefaultJcaJceHelper(), random, random) {
    override fun createAEADCipher(
        cipherName: String,
        algorithm: String,
        keySize: Int,
        isEncrypting: Boolean,
    ): TlsAEADCipherImpl {
        val platform = super.createAEADCipher(cipherName, algorithm, keySize, isEncrypting)
        return if ("GCM" in cipherName) ExactGcmSizes(platform, isEncrypting) else platform
    }
}

internal class ExactGcmSizes(
    private val platform: TlsAEADCipherImpl,
    private val encrypting: Boolean,
) : TlsAEADCipherImpl by platform {
    private var tagBytes = 16

    override fun init(nonce: ByteArray, macSize: Int) {
        tagBytes = macSize
        platform.init(nonce, macSize)
    }

    override fun getOutputSize(inputLength: Int): Int =
        if (encrypting) inputLength + tagBytes else inputLength - tagBytes
}
