package io.github.engmohamedhosny.routerpage.downloads

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebMessagePortCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.engmohamedhosny.routerpage.RpLog

/**
 * Opt-in WebView bridge for `blob:` downloads (plan §5). Mirrors `signin/CredentialChannel`'s
 * document-start nonce handshake using an isolated channel and nonce, carrying zero credentials.
 *
 * Lifecycle (main thread only, one instance per router WebView):
 * 1. Call [install] with the router's origins before the first load (opt-in).
 * 2. Call [connect] when a main-frame document commits (e.g. `onPageFinished` / `onPageCommitVisible`)
 *    with the committed origin and an [onOffer] callback to prompt SAF.
 * 3. Call [remove] when the router view closes.
 */
class BlobDownloadChannel(
    private val webView: WebView,
    private val maxBytes: Long = BlobDownloadProtocol.MAX_BLOB_BYTES,
) {
    private val nonce = BlobDownloadProtocol.newNonce()
    private var script: ScriptHandler? = null
    private var coordinator: BlobTransferCoordinator? = null

    /**
     * Registers [BlobDownloadProtocol]'s document-start helper for [origins]. Returns `false` when
     * the system WebView lacks required `androidx.webkit` features or rejects an origin rule.
     */
    @SuppressLint("RequiresFeature")
    fun install(origins: Set<String>): Boolean {
        if (!isSupported()) {
            RpLog.i("blob-channel: not supported by this WebView")
            return false
        }
        remove()
        script = try {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                BlobDownloadProtocol.script(nonce, maxBytes = maxBytes),
                origins,
            )
        } catch (e: IllegalArgumentException) {
            RpLog.i("blob-channel: origins refused (${e.javaClass.simpleName})")
            return false
        }
        RpLog.i("blob-channel: helper registered for $origins")
        return true
    }

    /**
     * Hands a fresh `MessagePort` to the main frame on [origin] using the private [nonce]. Any
     * previously open port (from an earlier document navigation) is closed first.
     */
    @SuppressLint("RequiresFeature")
    fun connect(
        origin: String,
        onOffer: (BlobOffer) -> Unit,
        onRejected: (reason: String, sizeBytes: Long?) -> Unit = { _, _ -> },
    ): Boolean {
        if (script == null) return false
        disconnect()
        return try {
            val ports = WebViewCompat.createWebMessageChannel(webView)
            val appPort = WebViewBlobPort(ports[0])
            val next = BlobTransferCoordinator(
                port = appPort,
                onOffer = onOffer,
                onRejected = onRejected,
                maxBytes = maxBytes,
            )
            ports[0].setWebMessageCallback(
                Handler(Looper.getMainLooper()),
                object : WebMessagePortCompat.WebMessageCallbackCompat() {
                    override fun onMessage(port: WebMessagePortCompat, message: WebMessageCompat?) {
                        message?.data?.let(next::onMessage)
                    }
                },
            )
            coordinator = next
            WebViewCompat.postWebMessage(
                webView,
                WebMessageCompat(nonce, arrayOf(ports[1])),
                Uri.parse(origin),
            )
            true
        } catch (e: RuntimeException) {
            RpLog.i("blob-channel: could not connect (${e.javaClass.simpleName})")
            disconnect()
            false
        }
    }

    /** Closes the active document's MessagePort while keeping the document-start script installed. */
    fun disconnect() {
        coordinator?.close()
        coordinator = null
    }

    /** Removes the document-start script and closes any active MessagePort. Call on router close. */
    @SuppressLint("RequiresFeature")
    fun remove() {
        disconnect()
        script?.remove()
        script = null
    }

    @SuppressLint("RequiresFeature")
    private class WebViewBlobPort(private val port: WebMessagePortCompat) : BlobPort {
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var closed = false

        private fun onMain(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action()
            } else {
                mainHandler.post(action)
            }
        }

        override fun send(message: String) {
            if (closed) return
            onMain {
                if (closed) return@onMain
                try {
                    port.postMessage(WebMessageCompat(message))
                } catch (_: Exception) {
                    // page already navigated away
                }
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            onMain {
                try {
                    port.close()
                } catch (_: Exception) {
                    // page already gone
                }
            }
        }
    }

    companion object {
        fun isSupported(): Boolean = listOf(
            WebViewFeature.DOCUMENT_START_SCRIPT,
            WebViewFeature.CREATE_WEB_MESSAGE_CHANNEL,
            WebViewFeature.POST_WEB_MESSAGE,
            WebViewFeature.WEB_MESSAGE_PORT_SET_MESSAGE_CALLBACK,
            WebViewFeature.WEB_MESSAGE_PORT_POST_MESSAGE,
            WebViewFeature.WEB_MESSAGE_PORT_CLOSE,
            WebViewFeature.WEB_MESSAGE_CALLBACK_ON_MESSAGE,
        ).all(WebViewFeature::isFeatureSupported)
    }
}
