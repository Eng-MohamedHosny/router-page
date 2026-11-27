package io.github.engmohamedhosny.routerpage.debug

import android.content.Context
import android.os.Build
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.proxy.TlsCryptos
import org.bouncycastle.tls.EncryptionAlgorithm
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Facts the M0 gates need from the device: WebView version, WebView features and platform crypto. */
object DeviceReport {
    fun log(context: Context) {
        val webView = WebViewCompat.getCurrentWebViewPackage(context)
        RpLog.i(
            "device api=${Build.VERSION.SDK_INT} abi=${Build.SUPPORTED_ABIS.firstOrNull()} " +
                "webview=${webView?.packageName} ${webView?.versionName}",
        )
        val features = listOf(
            WebViewFeature.PROXY_OVERRIDE,
            WebViewFeature.DOCUMENT_START_SCRIPT,
            WebViewFeature.CREATE_WEB_MESSAGE_CHANNEL,
            WebViewFeature.POST_WEB_MESSAGE,
            WebViewFeature.SERVICE_WORKER_BASIC_USAGE,
            WebViewFeature.SAFE_BROWSING_ENABLE,
        ).joinToString { "$it=${WebViewFeature.isFeatureSupported(it)}" }
        RpLog.i("features $features")

        val jca = TlsCryptos.jca
        RpLog.i(
            "JcaTlsCrypto 3des=${jca.hasEncryptionAlgorithm(EncryptionAlgorithm._3DES_EDE_CBC)} " +
                "aes128cbc=${jca.hasEncryptionAlgorithm(EncryptionAlgorithm.AES_128_CBC)} " +
                "aes256cbc=${jca.hasEncryptionAlgorithm(EncryptionAlgorithm.AES_256_CBC)} " +
                "upstream=${TlsCryptos.upstreamName} x25519=${TlsCryptos.platformHasX25519}",
        )
        for (name in listOf("DESede/CBC/NoPadding", "AES/CBC/NoPadding", "AES/GCM/NoPadding", "RSA/ECB/PKCS1Padding")) {
            val provider = try {
                Cipher.getInstance(name).provider.name
            } catch (e: Exception) {
                "unavailable (${e.javaClass.simpleName})"
            }
            RpLog.i("cipher $name provider=$provider")
        }
        RpLog.i("gcm platform getOutputSize(decrypt, 32 bytes)=${platformGcmDecryptSize(32)} (exact is 16)")
    }

    /** What the platform alone would report; see PlatformTlsCrypto for why it matters. */
    private fun platformGcmDecryptSize(inputLength: Int): String = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(ByteArray(16), "AES"), GCMParameterSpec(128, ByteArray(12)))
        cipher.getOutputSize(inputLength).toString()
    } catch (e: Exception) {
        e.javaClass.simpleName
    }
}
