package io.github.engmohamedhosny.routerpage.signin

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
import org.json.JSONObject
import java.security.SecureRandom

/**
 * The M0 spike of the credential channel (plan §7 and §16.2): a document-start helper that listens
 * in the capture phase, then a private MessagePort handed over with postWebMessage to one exact
 * origin. Only a DUMMY payload travels here; no credential exists yet.
 *
 * TODO(M3): the helper holds the model submit functions, and the vault supplies the payload.
 */
class CredentialChannel(private val webView: WebView) {

    private val nonce = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val main = Handler(Looper.getMainLooper())
    private var script: ScriptHandler? = null

    /** Registers the helper for exactly these origins, e.g. `http://192.168.1.1` and its https twin. */
    fun install(origins: Set<String>): Boolean {
        if (!isSupported()) {
            RpLog.i("channel: not supported by this WebView")
            return false
        }
        script = WebViewCompat.addDocumentStartJavaScript(webView, helper(nonce), origins)
        RpLog.i("channel: helper registered for $origins")
        return true
    }

    fun remove() {
        script?.remove()
        script = null
    }

    /**
     * Opens a channel to the main frame, waits for `ready` (no ready means skipped, not failed) and
     * sends the dummy payload over the port.
     *
     * @param origin the exact committed origin; Chromium delivers only to a main frame on it.
     */
    fun handshake(origin: String, onDone: (String) -> Unit) {
        if (script == null) return onDone("not-installed")
        val ports = WebViewCompat.createWebMessageChannel(webView)
        val ours = ports[0]
        var finished = false
        var ready = false
        fun finish(result: String) {
            if (finished) return
            finished = true
            try {
                ours.close()
            } catch (_: Exception) {
                // the page may already be gone
            }
            RpLog.i("channel: $origin result=$result")
            onDone(result)
        }
        ours.setWebMessageCallback(main, object : WebMessagePortCompat.WebMessageCallbackCompat() {
            override fun onMessage(port: WebMessagePortCompat, message: WebMessageCompat?) {
                val data = message?.data ?: return finish("empty-message")
                val reply = JSONObject(data)
                when (reply.optString("type")) {
                    "ready" -> {
                        ready = true
                        RpLog.i("channel: ready received, sourceWasNull=${reply.optBoolean("sourceNull")} top=${reply.optBoolean("top")}")
                        port.postMessage(
                            WebMessageCompat(
                                JSONObject().put("type", "dummy").put("value", DUMMY_VALUE).put("origin", origin).toString(),
                            ),
                        )
                    }
                    "verdict" -> finish("verdict=${reply.optString("verdict")} echo=${reply.optString("echo")}")
                    else -> finish("unexpected-message")
                }
            }
        })
        WebViewCompat.postWebMessage(webView, WebMessageCompat(nonce, arrayOf(ports[1])), Uri.parse(origin))
        main.postDelayed({ if (!ready) finish("skipped-no-ready") }, READY_TIMEOUT_MILLIS)
        main.postDelayed({ finish("timeout-no-verdict") }, VERDICT_TIMEOUT_MILLIS)
    }

    companion object {
        private const val DUMMY_VALUE = "m0-dummy-payload"
        private const val READY_TIMEOUT_MILLIS = 1_000L
        private const val VERDICT_TIMEOUT_MILLIS = 5_000L

        fun isSupported(): Boolean = listOf(
            WebViewFeature.DOCUMENT_START_SCRIPT,
            WebViewFeature.CREATE_WEB_MESSAGE_CHANNEL,
            WebViewFeature.POST_WEB_MESSAGE,
            WebViewFeature.WEB_MESSAGE_PORT_SET_MESSAGE_CALLBACK,
            WebViewFeature.WEB_MESSAGE_PORT_POST_MESSAGE,
            WebViewFeature.WEB_MESSAGE_PORT_CLOSE,
            WebViewFeature.WEB_MESSAGE_CALLBACK_ON_MESSAGE,
        ).all(WebViewFeature::isFeatureSupported)

        /**
         * Runs before any page script, in the main frame only. It accepts the single message with
         * the nonce, one port and no source window (only the app can post such a message), hides it
         * from the page, and from then on talks only over the port. [nonce] is hex, so it is safe
         * to place in the source.
         */
        private fun helper(nonce: String): String = """
            (function () {
              'use strict';
              if (window !== window.top) return;
              var stop = Event.prototype.stopImmediatePropagation;
              var NONCE = '$nonce';
              function onMessage(e) {
                if (e.data !== NONCE || !e.ports || e.ports.length !== 1 || e.source !== null) return;
                stop.call(e);
                window.removeEventListener('message', onMessage, true);
                var port = e.ports[0];
                port.onmessage = function (event) {
                  var msg = JSON.parse(event.data);
                  var verdict = (window === window.top && msg.origin === location.origin) ? 'ok' : 'origin';
                  port.postMessage(JSON.stringify({ type: 'verdict', verdict: verdict, echo: msg.value }));
                  port.close();
                };
                port.postMessage(JSON.stringify({ type: 'ready', sourceNull: e.source === null, top: window === window.top }));
              }
              window.addEventListener('message', onMessage, true);
            })();
        """.trimIndent()
    }
}
