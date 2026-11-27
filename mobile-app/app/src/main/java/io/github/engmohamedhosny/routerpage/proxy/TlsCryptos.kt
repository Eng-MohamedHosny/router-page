package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.tls.crypto.TlsCrypto
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import org.bouncycastle.tls.crypto.impl.jcajce.JcaTlsCrypto
import org.bouncycastle.tls.EncryptionAlgorithm
import java.security.KeyPairGenerator
import java.security.SecureRandom
import javax.crypto.KeyAgreement

/**
 * TLS crypto for bctls. The platform's primitives through [JcaTlsCrypto] are the rule; no JCA
 * provider is registered. [BcTlsCrypto] is only the fallback for a primitive the platform lacks.
 */
object TlsCryptos {
    private val random = SecureRandom()

    val jca: JcaTlsCrypto by lazy { PlatformTlsCrypto(random) }

    /** True when the platform has everything the legacy ladder may need. */
    val platformCoversLegacy: Boolean by lazy {
        jca.hasEncryptionAlgorithm(EncryptionAlgorithm._3DES_EDE_CBC) &&
            jca.hasEncryptionAlgorithm(EncryptionAlgorithm.AES_128_CBC) &&
            jca.hasEncryptionAlgorithm(EncryptionAlgorithm.AES_256_CBC)
    }

    val upstream: TlsCrypto by lazy { if (platformCoversLegacy) jca else BcTlsCrypto(random) }

    /**
     * bctls offers X25519 when the platform merely has the key agreement; only offer it to routers
     * when keys can be generated too.
     */
    val platformHasX25519: Boolean by lazy {
        runCatching {
            KeyPairGenerator.getInstance("X25519").generateKeyPair()
            KeyAgreement.getInstance("X25519")
        }.isSuccess
    }

    val upstreamName: String get() = if (upstream === jca) "JcaTlsCrypto" else "BcTlsCrypto"
}
