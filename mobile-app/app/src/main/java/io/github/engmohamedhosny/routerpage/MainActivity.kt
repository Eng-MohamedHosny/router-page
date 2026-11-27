package io.github.engmohamedhosny.routerpage

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import io.github.engmohamedhosny.routerpage.debug.DeviceReport
import io.github.engmohamedhosny.routerpage.signin.CredentialChannel
import io.github.engmohamedhosny.routerpage.ui.ChildWindowUi
import io.github.engmohamedhosny.routerpage.ui.DebugScreen
import io.github.engmohamedhosny.routerpage.web.ChildWindowRegistry
import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery
import io.github.engmohamedhosny.routerpage.web.RouterClient
import io.github.engmohamedhosny.routerpage.web.RouterError
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.SessionWipe
import io.github.engmohamedhosny.routerpage.web.Shims
import io.github.engmohamedhosny.routerpage.web.redactUrl
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * M0/M1 debug screen. Debug builds accept test extras (see [applyDebugExtras]); release builds
 * ignore the intent entirely, so no other app can steer them.
 */
class MainActivity : ComponentActivity() {

    private val transport by lazy { (application as App).transport }

    private var webView by mutableStateOf<WebView?>(null)
    private var webViewGeneration by mutableIntStateOf(0)

    private var url by mutableStateOf("")
    private var status by mutableStateOf("Starting")
    private var pageError by mutableStateOf<RouterError?>(null)
    private var pageErrorUrl: String? = null
    private var pendingExternalLink by mutableStateOf<Uri?>(null)

    private val childRegistry = ChildWindowRegistry<ChildWindowUi>(ChildWindowRegistry.DEFAULT_MAX_OPEN)
    private val childWindows = mutableStateListOf<ChildWindowUi>()
    private var nextChildId = 1

    private val crashRecovery = RenderCrashRecovery()
    private var channel: CredentialChannel? = null
    private lateinit var sessionReady: Deferred<Boolean>

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)

        // Exclude the Activity window from Autofill / Content Capture before creating any WebView.
        RouterWebView.disableAutofillAndContentCapture(window.decorView)

        val initialWebView = createMainWebView()
        webView = initialWebView

        setContent {
            val activeWebView = webView ?: return@setContent
            DebugScreen(
                url = url,
                onUrlChange = { url = it },
                onGo = ::go,
                status = status,
                webView = activeWebView,
                webViewKey = webViewGeneration,
                pageError = pageError,
                onRetryError = ::retryLastUrl,
                onDismissError = {
                    pageError = null
                    pageErrorUrl = null
                },
                pendingExternalLink = pendingExternalLink,
                onConfirmExternalLink = ::openExternalLink,
                onDismissExternalLink = { pendingExternalLink = null },
                childWindows = childWindows,
                onCloseChildWindow = ::closeChildWindow,
            )
        }

        // Both must be done before anything loads: the previous session is gone, and the WebView
        // is routed through the proxy.
        val wiped = lifecycleScope.async { SessionWipe.run(applicationContext, initialWebView) }
        sessionReady = lifecycleScope.async {
            wiped.await()
            val proxied = transport.ready.await()
            status = if (proxied) "Ready" else "WebView too old: update Android System WebView to open routers."
            proxied
        }
        if (savedInstanceState == null) applyDebugExtras(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDebugExtras(intent)
    }

    override fun onDestroy() {
        channel?.remove()
        channel = null
        closeAllChildWindows()
        webView?.let(RouterWebView::destroySafely)
        webView = null
        super.onDestroy()
    }

    private fun createMainWebView(): WebView {
        val view = RouterWebView.create(this)
        Shims.install(applicationContext, view)
        view.webViewClient = createRouterClient(isChild = false)
        view.webChromeClient = RouterWebView.Chrome(
            onCreateChildWindow = ::createChildWindow,
            onCloseChildWindow = ::closeChildWindow,
        )
        return view
    }

    private fun createRouterClient(isChild: Boolean): RouterClient = RouterClient(
        transport = transport,
        errorFor = transport::errorFor,
        onStatus = { if (!isChild) status = it },
        onMainFrameStarted = { _, startedUrl ->
            if (!isChild) {
                // Chromium can fire onReceivedHttpError before onPageStarted for the same failing
                // URL; only clear an error when navigating to a different URL (explicit loads also
                // clear pageError before loadUrl).
                if (startedUrl != pageErrorUrl) {
                    pageError = null
                    pageErrorUrl = null
                }
                crashRecovery.onNavigationStarted(startedUrl)
            }
        },
        onMainFrameFinished = { view, finishedUrl ->
            if (!isChild) {
                crashRecovery.onPageFinished(finishedUrl)
                onFinished(view, finishedUrl)
            }
        },
        onExternalLink = { sourceView, uri ->
            val scheme = uri.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") {
                pendingExternalLink = uri
                // If window.open() targeted an external link, close the empty popup behind the prompt.
                if (isChild && sourceView.url.isNullOrEmpty()) {
                    closeChildWindow(sourceView)
                }
            }
        },
        onMainFrameError = { _, errorUrl, error ->
            if (!isChild) {
                pageError = error
                pageErrorUrl = errorUrl
            }
        },
        onRenderProcessGoneCallback = { crashedView, didCrash ->
            handleRenderProcessGone(crashedView, didCrash)
        },
        onPageStartedFallbackShims = { view ->
            Shims.injectFallback(applicationContext, view)
        },
    )

    private fun createChildWindow(): WebView? {
        if (!childRegistry.canOpen()) {
            RpLog.event("child.cap") { "child window cap (${ChildWindowRegistry.DEFAULT_MAX_OPEN}) reached" }
            return null
        }
        val child = RouterWebView.create(this)
        Shims.install(applicationContext, child)
        child.webViewClient = createRouterClient(isChild = true)
        child.webChromeClient = RouterWebView.Chrome(
            onCreateChildWindow = ::createChildWindow,
            onCloseChildWindow = ::closeChildWindow,
        )
        val entry = ChildWindowUi(id = nextChildId++, webView = child)
        if (!childRegistry.add(entry)) {
            RouterWebView.destroySafely(child)
            return null
        }
        childWindows.add(entry)
        RpLog.event("child.open") { "opened child window count=${childRegistry.count}" }
        return child
    }

    private fun closeChildWindow(target: WebView) {
        val removed = childRegistry.removeFirst { it.webView === target } ?: return
        childWindows.removeAll { it.id == removed.id }
        RouterWebView.destroySafely(removed.webView)
        RpLog.event("child.close") { "closed child window remaining=${childRegistry.count}" }
    }

    private fun closeAllChildWindows() {
        val all = childRegistry.drainAll()
        childWindows.clear()
        for (entry in all) {
            RouterWebView.destroySafely(entry.webView)
        }
    }

    private fun handleRenderProcessGone(crashedView: WebView, didCrash: Boolean) {
        if (crashedView !== webView) {
            closeChildWindow(crashedView)
            return
        }
        RpLog.event("render.recover") { "recreating main WebView after renderer exit (didCrash=$didCrash)" }
        closeAllChildWindows()
        channel?.remove()
        channel = null

        val oldView = webView
        val replacement = createMainWebView()
        webView = replacement
        webViewGeneration++
        oldView?.let(RouterWebView::destroySafely)

        when (val action = crashRecovery.onRenderProcessGone()) {
            is RenderCrashRecovery.Action.ReloadOnce -> {
                pageError = null
                pageErrorUrl = null
                status = "Page crashed, reloading..."
                replacement.loadUrl(action.url)
            }
            RenderCrashRecovery.Action.Exhausted -> {
                status = "Page crashed; reload did not recover."
            }
            RenderCrashRecovery.Action.NoUrl -> {
                status = "Page crashed"
            }
        }
    }

    private fun openExternalLink(uri: Uri) {
        pendingExternalLink = null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        val externalIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            startActivity(externalIntent)
            RpLog.event("nav.external_opened")
        } catch (_: ActivityNotFoundException) {
            RpLog.event("nav.external_no_browser")
            status = "No browser app found to open external link."
        }
    }

    private fun go() {
        val text = url.trim()
        if (text.isEmpty()) return
        load(if ("://" in text) text else "http://$text")
    }

    private fun retryLastUrl() {
        val current = url.trim()
        if (current.isEmpty()) return
        load(if ("://" in current) current else "http://$current")
    }

    private fun load(address: String) {
        lifecycleScope.launch {
            if (!sessionReady.await()) return@launch
            pageError = null
            pageErrorUrl = null
            crashRecovery.onLoadRequested(address)
            RpLog.event("page.load") { "load ${redactUrl(address)}" }
            webView?.loadUrl(address)
        }
    }

    /**
     * Test hooks for the M0/M1 gates, debug builds only:
     *   url                 what to load
     *   rp.proxyAuthFault   "wrongRealm" or "wrongPassword"
     *   rp.channelProbe     run the dummy MessageChannel handshake after the page loads
     *   rp.channelOrigins   comma separated origins for the document-start helper
     *   rp.deviceReport     log WebView version, features and platform crypto
     *   rp.allowLoopback    put loopback in scope
     *   rp.directDial       dial directly instead of through the bound Wi-Fi network (emulators)
     */
    private fun applyDebugExtras(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.getBooleanExtra("rp.deviceReport", false)) DeviceReport.log(this)
        transport.scope.allowLoopback = intent.getBooleanExtra("rp.allowLoopback", false)
        transport.directDial = intent.getBooleanExtra("rp.directDial", false)
        val fault = intent.getStringExtra("rp.proxyAuthFault")
        transport.authGate.faultWrongRealm = fault == "wrongRealm"
        transport.authGate.faultWrongPassword = fault == "wrongPassword"

        val address = intent.getStringExtra("url") ?: return
        url = address
        channel?.remove()
        channel = null
        val activeView = webView ?: return
        if (intent.getBooleanExtra("rp.channelProbe", false)) {
            val origins = intent.getStringExtra("rp.channelOrigins")?.split(',')?.toSet() ?: bothSchemes(address)
            channel = CredentialChannel(activeView).takeIf { it.install(origins) }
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
