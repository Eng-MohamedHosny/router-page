package io.github.engmohamedhosny.routerpage

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import io.github.engmohamedhosny.routerpage.debug.DeviceReport
import io.github.engmohamedhosny.routerpage.signin.CredentialChannel
import io.github.engmohamedhosny.routerpage.ui.DebugScreen
import io.github.engmohamedhosny.routerpage.web.RouterClient
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.SessionWipe
import io.github.engmohamedhosny.routerpage.web.redactUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * M0 debug screen. Debug builds accept test extras (see [applyDebugExtras]); release builds ignore
 * the intent entirely, so no other app can steer them.
 */
class MainActivity : ComponentActivity() {

    private val transport by lazy { (application as App).transport }
    private lateinit var webView: WebView

    private var url by mutableStateOf("")
    private var status by mutableStateOf("Starting")

    private var channel: CredentialChannel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)

        webView = WebView(this)
        RouterWebView.configure(webView)
        webView.webViewClient = RouterClient(transport, onStatus = { status = it }, onMainFrameFinished = ::onFinished)
        webView.webChromeClient = RouterWebView.Chrome()

        setContent {
            DebugScreen(url, onUrlChange = { url = it }, onGo = ::go, status = status, webView = webView)
        }

        // Both must be done before anything loads: the previous session is gone, and the WebView
        // is routed through the proxy.
        val wiped = lifecycleScope.async { SessionWipe.run(applicationContext, webView) }
        sessionReady = lifecycleScope.async {
            wiped.await()
            val proxied = transport.ready.await()
            status = if (proxied) "Ready" else "WebView too old: update Android System WebView to open routers."
            proxied
        }
        if (savedInstanceState == null) applyDebugExtras(intent)
    }

    private lateinit var sessionReady: kotlinx.coroutines.Deferred<Boolean>

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDebugExtras(intent)
    }

    override fun onDestroy() {
        channel?.remove()
        webView.destroy()
        super.onDestroy()
    }

    private fun go() {
        val text = url.trim()
        if (text.isEmpty()) return
        load(if ("://" in text) text else "http://$text")
    }

    private fun load(address: String) {
        lifecycleScope.launch {
            if (!sessionReady.await()) return@launch
            RpLog.i("load ${redactUrl(address)}")
            webView.loadUrl(address)
        }
    }

    /**
     * Test hooks for the M0 gates, debug builds only:
     *   url                 what to load
     *   rp.proxyAuthFault   "wrongRealm" or "wrongPassword"
     *   rp.channelProbe     run the dummy MessageChannel handshake after the page loads
     *   rp.channelOrigins   comma separated origins for the document-start helper
     *   rp.deviceReport     log WebView version, features and platform crypto
     *   rp.allowLoopback    put loopback in scope
     */
    private fun applyDebugExtras(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.getBooleanExtra("rp.deviceReport", false)) DeviceReport.log(this)
        transport.scope.allowLoopback = intent.getBooleanExtra("rp.allowLoopback", false)
        val fault = intent.getStringExtra("rp.proxyAuthFault")
        transport.authGate.faultWrongRealm = fault == "wrongRealm"
        transport.authGate.faultWrongPassword = fault == "wrongPassword"

        val address = intent.getStringExtra("url") ?: return
        url = address
        channel?.remove()
        channel = null
        if (intent.getBooleanExtra("rp.channelProbe", false)) {
            val origins = intent.getStringExtra("rp.channelOrigins")?.split(',')?.toSet() ?: bothSchemes(address)
            channel = CredentialChannel(webView).takeIf { it.install(origins) }
        }
        load(address)
    }

    private fun onFinished(view: WebView, finishedUrl: String) {
        val probe = channel ?: return
        val origin = originOf(finishedUrl) ?: return
        probe.handshake(origin) { result -> status = "Channel: $result" }
    }

    private fun bothSchemes(address: String): Set<String> {
        val authority = Uri.parse(address).encodedAuthority ?: return emptySet()
        return setOf("http://$authority", "https://$authority")
    }

    private fun originOf(address: String): String? {
        val uri = Uri.parse(address)
        val scheme = uri.scheme?.takeIf { it == "http" || it == "https" } ?: return null
        val authority = uri.encodedAuthority ?: return null
        return "$scheme://$authority"
    }
}
