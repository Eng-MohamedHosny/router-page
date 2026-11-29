package io.github.engmohamedhosny.routerpage.web

import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.webkit.HttpAuthHandler
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import io.github.engmohamedhosny.routerpage.RouterTransport
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.signin.PageEvent

class RouterClient(
    private val transport: RouterTransport,
    private val onStatus: (String) -> Unit,
    private val onMainFrameStarted: (WebView, String) -> Unit = { _, _ -> },
    private val onMainFrameFinished: (WebView, String) -> Unit = { _, _ -> },
    private val onExternalLink: (WebView, Uri) -> Unit = { _, _ -> },
    private val onMainFrameError: (WebView, String, String?, RouterError) -> Unit = { _, _, _, _ -> },
    private val onRenderProcessGoneCallback: (WebView, Boolean) -> Unit = { _, _ -> },
    private val onPageStartedFallbackShims: (WebView) -> Unit = {},
    private val errorFor: (host: String, port: Int) -> String? = { _, _ -> null },
    /** This WebView's main frame: what it shows and loads. */
    private val frame: MainFrameTracker = MainFrameTracker(),
    /** Main-frame lifecycle only, for automatic sign-in. */
    private val onPageEvent: (WebView, PageEvent) -> Unit = { _, _ -> },
    /** A challenge that is not the proxy's. The callee must answer the handler. */
    private val onRouterAuth: (WebView, HttpAuthHandler, host: String, realm: String) -> Unit =
        { _, handler, _, _ -> handler.cancel() },
    /** The page's scale changed: a pinch, a double tap, `zoomBy` or a new layout. */
    private val onScaleChangedCallback: (WebView, oldScale: Float, newScale: Float) -> Unit = { _, _, _ -> },
) : WebViewClient() {

    @Volatile
    private var currentHost: String? = null

    /**
     * Fast, zero-DNS pre-filter (plan §3.1): reject non-http(s) schemes and PUBLIC IP literals
     * immediately with an empty 403. Hostnames and non-public IPs pass through to the proxy.
     */
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val uri = request.url
        return when (val decision = RequestPreFilter.evaluate(uri.scheme, uri.host)) {
            RequestPreFilter.Decision.Pass -> {
                if (request.isForMainFrame) frame.requested(uri.toString())
                null
            }
            is RequestPreFilter.Decision.Block -> {
                RpLog.event("prefilter.blocked") {
                    "prefilter blocked (${decision.reason}) ${redacted(uri.toString())} main=${request.isForMainFrame}"
                }
                RouterWebView.forbiddenResponse()
            }
        }
    }

    /**
     * Only http and https may navigate (plan §5). Public main-frame http(s) links are handed to
     * [onExternalLink] for user confirmation before opening in the system browser; non-http(s)
     * schemes (`intent:`, `file:`, `content:`, `javascript:`, `android-app:`, etc.) are blocked.
     */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        return when (
            val decision = NavigationPolicy.evaluate(
                scheme = uri.scheme,
                host = uri.host,
                isMainFrame = request.isForMainFrame,
                currentHost = currentHost,
            )
        ) {
            NavigationPolicy.Decision.Allow -> {
                // also the only word of a server redirect before its target may challenge
                if (request.isForMainFrame) frame.requested(uri.toString())
                false
            }
            NavigationPolicy.Decision.ExternalLink -> {
                RpLog.event("nav.external") { "external link ${redacted(uri.toString())}" }
                onExternalLink(view, uri)
                true
            }
            is NavigationPolicy.Decision.Block -> {
                RpLog.event("nav.blocked") {
                    "blocked navigation (${decision.reason}) to a ${uri.scheme?.lowercase()}: URL"
                }
                true
            }
        }
    }

    override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String?, realm: String?) {
        when (val decision = transport.authGate.onChallenge(host, realm)) {
            is ProxyAuthGate.Decision.Supply -> {
                RpLog.event("auth.proxy.supply") {
                    "auth challenge host='$host' realmMatches=true: supplying the proxy credential"
                }
                handler.proceed(decision.username, decision.password)
            }
            ProxyAuthGate.Decision.GiveUp -> {
                RpLog.event("auth.proxy.give_up") {
                    "auth challenge host='$host': proxy credential rejected repeatedly, giving up"
                }
                handler.cancel()
            }
            ProxyAuthGate.Decision.NotProxy -> {
                val proxyHost = transport.authGate.isProxyHost(host)
                // never a prompt, and never a saved password, for something claiming to be the proxy
                val refuse = proxyHost || host == null
                RpLog.event(if (refuse) "auth.router.cancel" else "auth.router") {
                    "auth challenge host='$host' proxyHost=$proxyHost realmMatches=false: not the proxy" +
                        if (refuse) ", cancelled" else ""
                }
                if (host == null || proxyHost) handler.cancel() else onRouterAuth(view, handler, host, realm.orEmpty())
            }
        }
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        val url = Uri.parse(error.url)
        val der = CertPolicy.derOf(error)
        val ours = CertPolicy.matches(url.host, der, transport.ca::mintedDer)
        RpLog.event(if (ours) "ssl.proceed" else "ssl.cancel") {
            "ssl error ${url.scheme}://${url.host}:${url.port}${url.path} primary=${error.primaryError} " +
                "der=${der?.size ?: "none"} (api ${Build.VERSION.SDK_INT}) -> ${if (ours) "proceed" else "cancel"}"
        }
        if (ours) handler.proceed() else handler.cancel()
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        currentHost = Uri.parse(url).host
        frame.started(url)
        RpLog.event("page.started") { "page started ${redacted(url)}" }
        onStatus("Loading ${redacted(url)}")
        onMainFrameStarted(view, url)
        onPageStartedFallbackShims(view)
        onPageEvent(view, PageEvent.Started(url))
    }

    override fun onPageFinished(view: WebView, url: String) {
        currentHost = Uri.parse(url).host ?: currentHost
        frame.finished(url)
        RpLog.event("page.finished") { "page finished ${redacted(url)}" }
        RpLog.debug { "title='${view.title?.take(80)}'" }
        onStatus("Loaded ${redacted(url)}")
        onMainFrameFinished(view, url)
        onPageEvent(view, PageEvent.Finished(url))
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        frame.historyChanged(url)
        RpLog.debug { "history ${redacted(url)}" }
        onPageEvent(view, PageEvent.HistoryChanged(url))
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) {
            val mapped = RouterError.resolveMainFrameLoadError(error.errorCode, error.description) {
                lookupProxyErrorCode(request.url)
            }
            RpLog.event("load.error.${mapped.code}") {
                "load error ${redacted(request.url.toString())} main=true code=${mapped.code}: " +
                    "${error.errorCode} ${error.description}"
            }
            onStatus("Error: ${mapped.code}")
            onMainFrameError(view, request.url.toString(), request.method, mapped)
            frame.failed(request.url.toString())
            onPageEvent(view, PageEvent.LoadError(request.url.toString()))
        } else {
            RpLog.event("load.error") {
                "load error ${redacted(request.url.toString())} main=false: ${error.errorCode} ${error.description}"
            }
        }
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
        if (request.isForMainFrame) {
            onPageEvent(view, PageEvent.HttpError(request.url.toString(), errorResponse.statusCode))
        }
        val proxyError = if (request.isForMainFrame) {
            RouterError.resolveMainFrameHttpError(errorResponse.responseHeaders) { lookupProxyErrorCode(request.url) }
        } else {
            null
        }
        if (proxyError != null) {
            RpLog.event("http.proxy_error.${proxyError.code}") {
                "http ${errorResponse.statusCode} proxyError=${proxyError.code} ${redacted(request.url.toString())}"
            }
            onStatus("Error: ${proxyError.code}")
            onMainFrameError(view, request.url.toString(), request.method, proxyError)
        } else {
            RpLog.event("http.error") {
                "http ${errorResponse.statusCode} ${redacted(request.url.toString())} main=${request.isForMainFrame}"
            }
        }
    }

    override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
        onScaleChangedCallback(view, oldScale, newScale)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        RpLog.event("render.gone") {
            "render process gone didCrash=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()}"
        }
        onRenderProcessGoneCallback(view, detail.didCrash())
        return true
    }

    private fun lookupProxyErrorCode(uri: Uri): String? {
        val host = uri.host?.let(IpLiteralClassifier::normalizeHost)?.takeIf { it.isNotEmpty() } ?: return null
        val port = RouterError.effectivePort(uri.scheme, uri.port)
        return errorFor(host, port)
    }

    private fun redacted(url: String): String = redactUrl(url)
}
