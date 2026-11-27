package io.github.engmohamedhosny.routerpage

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import io.github.engmohamedhosny.routerpage.proxy.EphemeralCa
import io.github.engmohamedhosny.routerpage.proxy.ProxyCredentials
import io.github.engmohamedhosny.routerpage.proxy.ProxyServer
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.web.ProxyAuthGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

class App : Application() {
    /** ProxyController is process-wide, so the proxy lives as long as the process (plan §3.1). */
    lateinit var transport: RouterTransport
        private set

    override fun onCreate() {
        super.onCreate()
        transport = RouterTransport().also { it.start() }
    }
}

/** The in-app proxy and the WebView's registration with it. */
class RouterTransport {
    private val credentials = ProxyCredentials.random()
    val scope = Scope()
    val ca = EphemeralCa()

    val authGate: ProxyAuthGate = ProxyAuthGate(credentials, { proxy.port })

    private val proxy: ProxyServer =
        ProxyServer(credentials, scope, ca, RpLog::i, onAuthenticated = { authGate.onAuthenticated() })

    private val overrideReady = CompletableDeferred<Boolean>()

    /**
     * Completes with true once the WebView is routed through the proxy, or false when this WebView
     * cannot do that. Nothing may be loaded unless it is true.
     */
    val ready: Deferred<Boolean> get() = overrideReady

    fun start() {
        val port = proxy.start()
        RpLog.i("proxy listening on 127.0.0.1:$port")
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            RpLog.i("PROXY_OVERRIDE not supported: the WebView is too old")
            overrideReady.complete(false)
            return
        }
        // No addDirect(): if the proxy is unreachable, loads fail instead of going out directly.
        // removeImplicitRules(): even loopback goes through the proxy.
        val config = ProxyConfig.Builder()
            .addProxyRule("127.0.0.1:$port")
            .removeImplicitRules()
            .build()
        val main = Handler(Looper.getMainLooper())
        ProxyController.getInstance().setProxyOverride(config, { main.post(it) }) {
            RpLog.i("proxy override in place")
            overrideReady.complete(true)
        }
    }
}
