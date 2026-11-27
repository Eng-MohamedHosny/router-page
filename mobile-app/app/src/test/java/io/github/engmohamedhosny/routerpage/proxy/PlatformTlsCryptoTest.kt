package io.github.engmohamedhosny.routerpage.proxy

import org.bouncycastle.tls.crypto.impl.TlsAEADCipherImpl
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformTlsCryptoTest {

    /** Reports an upper bound when decrypting, as Android 7.0 does. */
    private object UpperBoundCipher : TlsAEADCipherImpl {
        override fun setKey(key: ByteArray, keyOff: Int, keyLen: Int) = Unit
        override fun init(nonce: ByteArray, macSize: Int) = Unit
        override fun getOutputSize(inputLength: Int) = inputLength + 16
        override fun doFinal(
            additionalData: ByteArray?, input: ByteArray, inputOffset: Int, inputLength: Int, output: ByteArray, outputOffset: Int,
        ) = 0
    }

    @Test
    fun `GCM sizes are exact whatever the platform reports`() {
        val decrypting = ExactGcmSizes(UpperBoundCipher, encrypting = false).apply { init(ByteArray(12), 16) }
        val encrypting = ExactGcmSizes(UpperBoundCipher, encrypting = true).apply { init(ByteArray(12), 16) }

        assertEquals(24, decrypting.getOutputSize(40))
        assertEquals(56, encrypting.getOutputSize(40))
    }
}
