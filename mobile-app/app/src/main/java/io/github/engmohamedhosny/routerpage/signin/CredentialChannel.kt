package io.github.engmohamedhosny.routerpage.signin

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The WebView side of the credential channel: registers [CredentialHelper]'s document-start script
 * for one router, and opens private MessagePorts to it with postWebMessage to one exact origin.
 * Main thread only. One instance per WebView and router open.
 *
 * @param submitFunctions [ModelRegistry.submitFunctions]
 */
class CredentialChannel(
    private val webView: WebView,
    private val submitFunctions: Map<String, String> = emptyMap(),
) {
    private val nonce = CredentialHelper.newNonce()
    private var script: ScriptHandler? = null

    /**
     * Registers the helper for exactly these origins ([RouterAddress.helperOrigins]). Call before
     * the first load. False when this WebView lacks a needed feature: no automatic sign-in then.
     */
    @SuppressLint("RequiresFeature")
    fun install(origins: Set<String>): Boolean {
        if (!isSupported()) {
            RpLog.i("channel: not supported by this WebView")
            return false
        }
        remove()
        script = try {
            WebViewCompat.addDocumentStartJavaScript(webView, CredentialHelper.script(submitFunctions, nonce), origins)
        } catch (e: IllegalArgumentException) {
            // an address WebView does not accept as an origin rule
            RpLog.i("channel: origins refused (${e.javaClass.simpleName})")
            return false
        }
        RpLog.i("channel: helper registered for $origins")
        return true
    }

    /** Call when the router is closed. */
    @SuppressLint("RequiresFeature")
    fun remove() {
        script?.remove()
        script = null
    }

    /**
     * Opens a channel to the main frame. Chromium delivers it only to a main frame on [origin]; the
     * helper answers `ready` on the port.
     */
    @SuppressLint("RequiresFeature")
    fun open(origin: String): CredentialPort? {
        if (script == null) return null
        return try {
            val ports = WebViewCompat.createWebMessageChannel(webView)
            val port = WebViewPort(ports[0])
            WebViewCompat.postWebMessage(webView, WebMessageCompat(nonce, arrayOf(ports[1])), Uri.parse(origin))
            port
        } catch (e: RuntimeException) {
            RpLog.i("channel: could not open (${e.javaClass.simpleName})")
            null
        }
    }

    /**
     * The M0 debug probe (`rp.channelProbe`): a round trip with no credential and no model, so the
     * expected answer is `verdict=dom`.
     */
    fun handshake(origin: String, onDone: (String) -> Unit) {
        val port = open(origin) ?: return onDone("not-installed")
        CoroutineScope(Dispatchers.Main).launch {
            val result = try {
                if (!CredentialHelper.isReady(withTimeoutOrNull(1_000L) { port.receive() })) {
                    "skipped-no-ready"
                } else {
                    port.send(CredentialHelper.payload("probe", "", CharArray(0), origin, null))
                    val verdict = CredentialHelper.verdict(withTimeoutOrNull(5_000L) { port.receive() })
                    if (verdict == null) "timeout-no-verdict" else "verdict=$verdict"
                }
            } finally {
                port.close()
            }
            RpLog.i("channel: $origin result=$result")
            onDone(result)
        }
    }

    @SuppressLint("RequiresFeature")
    private class WebViewPort(private val port: WebMessagePortCompat) : CredentialPort {
        private val inbox = Channel<String>(Channel.UNLIMITED)
        private var closed = false

        init {
            port.setWebMessageCallback(
                Handler(Looper.getMainLooper()),
                object : WebMessagePortCompat.WebMessageCallbackCompat() {
                    override fun onMessage(port: WebMessagePortCompat, message: WebMessageCompat?) {
                        message?.data?.let { inbox.trySend(it) }
                    }
                },
            )
        }

        override suspend fun receive(): String? = inbox.receiveCatching().getOrNull()

        override fun send(message: String) {
            if (!closed) port.postMessage(WebMessageCompat(message))
        }

        override fun close() {
            if (closed) return
            closed = true
            inbox.close()
            try {
                port.close()
            } catch (_: Exception) {
                // the page may already be gone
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
