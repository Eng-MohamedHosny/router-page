package io.github.engmohamedhosny.routerpage.web

import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.engmohamedhosny.routerpage.RouterTransport
import io.github.engmohamedhosny.routerpage.RpLog

class RouterClient(
    private val transport: RouterTransport,
    private val onStatus: (String) -> Unit,
    private val onMainFrameFinished: (WebView, String) -> Unit = { _, _ -> },
) : WebViewClient() {

    /** Only http and https may navigate (plan §5). The proxy decides which hosts. */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val scheme = request.url.scheme?.lowercase()
        val allowed = scheme == "http" || scheme == "https"
        if (!allowed) RpLog.i("blocked navigation to a $scheme: URL")
        return !allowed
    }

    override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String?, realm: String?) {
        when (val decision = transport.authGate.onChallenge(host, realm)) {
            is ProxyAuthGate.Decision.Supply -> {
                RpLog.i("auth challenge host='$host' realmMatches=true: supplying the proxy credential")
                handler.proceed(decision.username, decision.password)
            }
            ProxyAuthGate.Decision.GiveUp -> {
                RpLog.i("auth challenge host='$host': proxy credential rejected repeatedly, giving up")
                handler.cancel()
            }
            ProxyAuthGate.Decision.NotProxy -> {
                // Router sign-in arrives in M3; until then every router challenge is cancelled.
                RpLog.i(
                    "auth challenge host='$host' proxyHost=${transport.authGate.isProxyHost(host)} " +
                        "realmMatches=false: not the proxy, cancelled",
                )
                handler.cancel()
            }
        }
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        val url = Uri.parse(error.url)
        val der = CertPolicy.derOf(error)
        val ours = CertPolicy.matches(url.host, der, transport.ca::mintedDer)
        RpLog.i(
            "ssl error ${url.scheme}://${url.host}:${url.port}${url.path} primary=${error.primaryError} " +
                "der=${der?.size ?: "none"} (api ${Build.VERSION.SDK_INT}) -> ${if (ours) "proceed" else "cancel"}",
        )
        if (ours) handler.proceed() else handler.cancel()
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        RpLog.i("page started ${redacted(url)}")
        onStatus("Loading ${redacted(url)}")
    }

    override fun onPageFinished(view: WebView, url: String) {
        RpLog.i("page finished ${redacted(url)}")
        RpLog.debug { "title='${view.title?.take(80)}'" }
        onStatus("Loaded ${redacted(url)}")
        onMainFrameFinished(view, url)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        RpLog.i(
            "load error ${redacted(request.url.toString())} main=${request.isForMainFrame}: " +
                "${error.errorCode} ${error.description}",
        )
        if (request.isForMainFrame) onStatus("Error: ${error.description}")
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
        RpLog.i("http ${errorResponse.statusCode} ${redacted(request.url.toString())} main=${request.isForMainFrame}")
    }

    private fun redacted(url: String): String = redactUrl(url)
}
