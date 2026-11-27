package io.github.engmohamedhosny.routerpage

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.webkit.HttpAuthHandler
import android.webkit.WebView
import android.widget.Toast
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
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.CredentialChannel
import io.github.engmohamedhosny.routerpage.signin.PageEvent
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import io.github.engmohamedhosny.routerpage.signin.SignInDeps
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.ui.ChildWindowUi
import io.github.engmohamedhosny.routerpage.ui.DebugScreen
import io.github.engmohamedhosny.routerpage.ui.ManualAuthUi
import io.github.engmohamedhosny.routerpage.ui.RouterDraft
import io.github.engmohamedhosny.routerpage.ui.RouterRow
import io.github.engmohamedhosny.routerpage.ui.SignInActions
import io.github.engmohamedhosny.routerpage.ui.SignInUi
import io.github.engmohamedhosny.routerpage.web.ChildWindowRegistry
import io.github.engmohamedhosny.routerpage.web.MainFrameTracker
import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery
import io.github.engmohamedhosny.routerpage.web.RouterClient
import io.github.engmohamedhosny.routerpage.web.RouterError
import io.github.engmohamedhosny.routerpage.web.RouterSignIn
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.SessionWipe
import io.github.engmohamedhosny.routerpage.web.Shims
import io.github.engmohamedhosny.routerpage.web.SignInText
import io.github.engmohamedhosny.routerpage.web.WifiBssidSource
import io.github.engmohamedhosny.routerpage.web.redactUrl
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * The debug screen's activity (the designed UI is M2). Every router open gets a fresh WebView, a
 * wiped session and, for a saved router, one [RouterSignIn]. Debug builds accept test extras (see
 * [applyDebugExtras]); release builds ignore the intent entirely, so no other app can steer them.
 */
class MainActivity : ComponentActivity(), SignInActions {

    private val app by lazy { application as App }
    private val transport by lazy { app.transport }
    private val routerRepository by lazy { app.signInStorage.routers }

    private var webView by mutableStateOf<WebView?>(null)
    private var webViewGeneration by mutableIntStateOf(0)

    /** The main WebView's main frame; replaced with it. */
    private var mainFrame = MainFrameTracker()

    private var url by mutableStateOf("")
    private var status by mutableStateOf("Starting")
    private var pageError by mutableStateOf<RouterError?>(null)
    private var pageErrorUrl: String? = null
    private var pendingExternalLink by mutableStateOf<Uri?>(null)

    private val childRegistry = ChildWindowRegistry<ChildWindowUi>(ChildWindowRegistry.DEFAULT_MAX_OPEN)
    private val childWindows = mutableStateListOf<ChildWindowUi>()
    private var nextChildId = 1

    private val crashRecovery = RenderCrashRecovery()
    private var channelProbe: CredentialChannel? = null
    private lateinit var sessionReady: Deferred<Boolean>
    private var openJob: Job? = null

    // ---- sign-in
    private var signIn: RouterSignIn? = null
    private var openRouterId: String? = null
    private var routers by mutableStateOf(emptyList<RouterRow>())
    private var showRouterList by mutableStateOf(true)
    private var editor by mutableStateOf<RouterDraft?>(null)
    private var editorError by mutableStateOf<String?>(null)
    private var sessionOpen by mutableStateOf(false)
    private var signInLine by mutableStateOf("")
    private var question by mutableStateOf<SignInEvent.AskConfirmation?>(null)
    private var challenge by mutableStateOf<Challenge?>(null)

    private class Challenge(val handler: HttpAuthHandler, val ui: ManualAuthUi)

    /** Debug builds only: what the engine said, for the instrumented tests. Never a secret. */
    internal val signInTrace = ArrayList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)

        // Exclude the Activity window from Autofill / Content Capture before creating any WebView.
        RouterWebView.disableAutofillAndContentCapture(window.decorView)

        val initialWebView = createMainWebView()
        webView = initialWebView
        refreshRouters()

        setContent {
            val activeWebView = webView ?: return@setContent
            DebugScreen(
                url = url,
                onUrlChange = { url = it },
                onGo = ::go,
                status = status,
                webView = activeWebView,
                signIn = SignInUi(
                    routers = routers,
                    showRouters = showRouterList,
                    editor = editor,
                    editorError = editorError,
                    sessionOpen = sessionOpen,
                    line = signInLine,
                    confirm = question?.let { SignInText.confirm(it.request) },
                    manualAuth = challenge?.ui,
                ),
                actions = this,
                webViewKey = webViewGeneration,
                pageError = pageError,
                onRetryError = ::retry,
                onDismissError = ::clearPageError,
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
        openJob?.cancel()
        endSession()
        webView?.let(RouterWebView::destroySafely)
        webView = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ WebViews

    private fun createMainWebView(): WebView {
        val view = RouterWebView.create(this)
        Shims.install(applicationContext, view)
        mainFrame = MainFrameTracker()
        view.webViewClient = createRouterClient(isChild = false, frame = mainFrame)
        view.webChromeClient = RouterWebView.Chrome(
            onCreateChildWindow = ::createChildWindow,
            onCloseChildWindow = ::closeChildWindow,
        )
        return view
    }

    /** A new main WebView in place of the old one, which is destroyed with its page and scripts. */
    private fun replaceWebView(): WebView {
        val old = webView
        val replacement = createMainWebView()
        webView = replacement
        webViewGeneration++
        old?.let(RouterWebView::destroySafely)
        return replacement
    }

    private fun createRouterClient(isChild: Boolean, frame: MainFrameTracker): RouterClient = RouterClient(
        transport = transport,
        errorFor = transport::errorFor,
        onStatus = { if (!isChild) status = it },
        onMainFrameStarted = { _, startedUrl ->
            if (!isChild) {
                // Chromium can fire onReceivedHttpError before onPageStarted for the same failing
                // URL; only clear an error when navigating to a different URL (explicit loads also
                // clear pageError before loadUrl).
                if (startedUrl != pageErrorUrl) clearPageError()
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
        frame = frame,
        onPageEvent = { view, event -> onPageEvent(view, event) },
        onRouterAuth = ::onRouterAuth,
    )

    private fun createChildWindow(): WebView? {
        if (!childRegistry.canOpen()) {
            RpLog.event("child.cap") { "child window cap (${ChildWindowRegistry.DEFAULT_MAX_OPEN}) reached" }
            return null
        }
        val child = RouterWebView.create(this)
        Shims.install(applicationContext, child)
        child.webViewClient = createRouterClient(isChild = true, frame = MainFrameTracker())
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
        // The reload below is the same open: no second sign-in attempt, so no new orchestrator.
        endSession()
        val replacement = replaceWebView()

        when (val action = crashRecovery.onRenderProcessGone()) {
            is RenderCrashRecovery.Action.ReloadOnce -> {
                clearPageError()
                status = "Page crashed, reloading..."
                mainFrame.requested(action.url)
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

    private fun clearPageError() {
        pageError = null
        pageErrorUrl = null
    }

    // ------------------------------------------------------------------ one open

    private fun go() {
        val text = url.trim()
        if (text.isEmpty()) return
        open(if ("://" in text) text else "http://$text", routerId = null)
    }

    /** A saved router: with automatic sign-in when it has a saved one. */
    override fun openRouter(id: String) {
        val router = routerRepository.get(id) ?: return
        val saved = router.address.trim()
        // once bound to https, the first request already goes there
        val address = if ("://" in saved) saved else "${router.binding?.scheme?.ifEmpty { null } ?: "http"}://$saved"
        open(address, routerId = id)
    }

    /**
     * Opens [address] as a new session: the previous one is cancelled at once, then the WebView is
     * replaced and the session wiped, and only then the page loads.
     */
    private fun open(address: String, routerId: String?, probeOrigins: Set<String>? = null) {
        url = address
        showRouterList = false
        editor = null
        openJob?.cancel()
        endSession()
        openJob = lifecycleScope.launch {
            if (!sessionReady.await()) return@launch
            val view = replaceWebView()
            SessionWipe.run(applicationContext, view)

            val router = routerId?.let(routerRepository::get)
            val routerAddress = router?.parsedAddress
            if (routerAddress != null) {
                // the helper must be registered before the first load
                signIn = createSignIn(router.id, view, routerAddress)
            }
            if (probeOrigins != null) {
                channelProbe = CredentialChannel(view).takeIf { it.install(probeOrigins) }
            }
            openRouterId = routerId
            sessionOpen = true
            clearPageError()
            crashRecovery.onLoadRequested(address)
            RpLog.event("page.load") { "load ${redactUrl(address)}" }
            mainFrame.requested(address)
            view.loadUrl(address)
        }
    }

    private fun createSignIn(
        routerId: String,
        view: WebView,
        address: io.github.engmohamedhosny.routerpage.signin.RouterAddress,
    ): RouterSignIn {
        var created: RouterSignIn? = null
        val models = app.signInModels
        val session = RouterSignIn(routerId, view, mainFrame, address, models.submitFunctions, lifecycleScope) { page ->
            SignInDeps(
                routers = routerRepository,
                vault = app.signInStorage.vault,
                models = models,
                page = page,
                certs = transport.upstreamCerts,
                pin = transport.signInPin,
                // an event of a session that was replaced is dropped
                events = { event -> if (created != null && created === signIn) onSignInEvent(event) },
                clock = SystemClock::elapsedRealtime,
                bssid = WifiBssidSource(applicationContext),
                log = { line -> RpLog.event("signin.step") { line } },
            )
        }
        created = session
        return session
    }

    /** Ends the current open: no further attempt, no pending question, the helper removed. */
    private fun endSession() {
        val ending = signIn
        signIn = null
        question = null
        challenge?.handler?.cancel()
        challenge = null
        ending?.close()
        channelProbe?.remove()
        channelProbe = null
        closeAllChildWindows()
        openRouterId = null
        sessionOpen = false
        signInLine = ""
    }

    override fun closeRouter() {
        openJob?.cancel()
        endSession()
        url = ""
        clearPageError()
        showRouterList = true
        openJob = lifecycleScope.launch {
            if (!sessionReady.await()) return@launch
            val view = replaceWebView()
            SessionWipe.run(applicationContext, view)
            status = "Ready"
        }
    }

    /** The same open: nothing is sent again. */
    override fun reload() {
        clearPageError()
        webView?.reload()
    }

    private fun retry() {
        val target = pageErrorUrl ?: url.trim()
        if (target.isEmpty()) return
        if (!sessionOpen) return go()
        clearPageError()
        mainFrame.requested(target)
        webView?.loadUrl(target)
    }

    private fun onPageEvent(view: WebView, event: PageEvent) {
        if (view === webView) signIn?.onPageEvent(event)
    }

    // ------------------------------------------------------------------ sign-in events

    private fun onSignInEvent(event: SignInEvent) {
        trace(event)
        if (event is SignInEvent.AskConfirmation) {
            question = event
            return
        }
        if (event is SignInEvent.Finished) {
            RpLog.event("signin.${SignInText.word(event.outcome)}") { event.outcome.toString() }
            refreshRouters()
        }
        val message = SignInText.message(event)
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        signInLine = when {
            event is SignInEvent.Finished && message == null ->
                if (signInLine.isEmpty()) "Sign-in: ${event.outcome}" else "$signInLine (${event.outcome})"
            event is SignInEvent.Finished -> "$message (${event.outcome})"
            else -> message ?: signInLine
        }
    }

    private fun trace(event: SignInEvent) {
        if (!BuildConfig.DEBUG) return
        signInTrace += when (event) {
            is SignInEvent.AskConfirmation -> "ask:${event.request.reason}"
            is SignInEvent.SigningIn -> "signing-in"
            is SignInEvent.SignedInAutomatically -> "signed-in"
            SignInEvent.NotSupported -> "not-supported"
            SignInEvent.Captcha -> "captcha"
            SignInEvent.Busy -> "busy"
            SignInEvent.PasswordNeeded -> "password-needed"
            is SignInEvent.Finished -> "finished:${event.outcome}"
        }
    }

    override fun answer(answer: ConfirmAnswer) {
        val asked = question ?: return
        // cleared first: answering may raise the next question at once
        question = null
        asked.answer(answer)
    }

    // ------------------------------------------------------------------ HTTP auth

    private fun onRouterAuth(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
        // child windows get no sign-in, and a prompt would sit hidden behind them
        if (view !== webView) return handler.cancel()
        val session = signIn
        if (session == null) {
            askManually(handler, host, realm)
        } else {
            session.onHttpAuth(handler, host, realm) { askManually(handler, host, realm) }
        }
    }

    private fun askManually(handler: HttpAuthHandler, host: String, realm: String) {
        // one prompt at a time, and none over the sign-in question
        if (challenge != null || question != null) return handler.cancel()
        challenge = Challenge(handler, ManualAuthUi(host, realm))
    }

    override fun manualSignIn(user: String, password: String) {
        val open = challenge ?: return
        challenge = null
        open.handler.proceed(user, password)
    }

    override fun cancelManualSignIn() {
        val open = challenge ?: return
        challenge = null
        open.handler.cancel()
    }

    // ------------------------------------------------------------------ saved routers

    private fun refreshRouters() {
        routers = routerRepository.list().map {
            RouterRow(it.id, it.name, it.address, it.hasPassword, it.unencrypted)
        }
    }

    override fun showRouters(show: Boolean) {
        showRouterList = show
        if (!show) editor = null
    }

    override fun addRouter() {
        editorError = null
        editor = RouterDraft(id = null)
    }

    override fun editRouter(id: String) {
        val router = routerRepository.get(id) ?: return
        editorError = null
        editor = RouterDraft(
            id = id,
            name = router.name,
            address = router.address,
            user = router.user,
            remember = router.hasPassword,
            hasSignIn = router.hasPassword,
        )
    }

    override fun saveRouter(draft: RouterDraft, password: CharArray) {
        try {
            if (draft.remember && !draft.hasSignIn && password.isEmpty()) {
                editorError = "Type the password, or turn off Remember sign-in."
                return
            }
            val kept = password.takeIf { draft.remember }
            val id = draft.id
            // editing the open router changes what may be sent: that open ends here
            if (id != null && id == openRouterId) closeRouter()
            val result = if (id == null) {
                routerRepository.add(draft.name, draft.address, draft.user, kept)
            } else {
                // validated first, so that a bad edit does not cost the saved sign-in
                val checked = routerRepository.update(id, draft.name, draft.address, draft.user, kept)
                if (checked is SaveResult.Saved && !draft.remember) routerRepository.forgetSignIn(id)
                checked
            }
            editorError = when (result) {
                is SaveResult.Saved -> null
                SaveResult.BadName -> "Type a name."
                SaveResult.BadAddress -> "That is not a router address."
                SaveResult.NoSuchRouter -> "This router no longer exists."
                SaveResult.NotStored -> "Could not save on this device."
            }
            if (result is SaveResult.Saved) {
                editor = null
                showRouterList = true
            }
        } finally {
            password.fill('\u0000')
            refreshRouters()
        }
    }

    override fun cancelEdit() {
        editor = null
        editorError = null
    }

    override fun forgetSignIn(id: String) {
        if (id == openRouterId) closeRouter()
        routerRepository.forgetSignIn(id)
        refreshRouters()
    }

    override fun deleteRouter(id: String) {
        if (id == openRouterId) closeRouter()
        routerRepository.remove(id)
        refreshRouters()
    }

    // ------------------------------------------------------------------ debug hooks

    /**
     * Test hooks for the M0/M1 gates, debug builds only:
     *   url                 what to load (no saved router, so no sign-in)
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
        val probeOrigins = if (intent.getBooleanExtra("rp.channelProbe", false)) {
            intent.getStringExtra("rp.channelOrigins")?.split(',')?.toSet() ?: bothSchemes(address)
        } else {
            null
        }
        open(address, routerId = null, probeOrigins = probeOrigins)
    }

    /**
     * Debug builds only: runs each model's credential-free probe on the current page, for the
     * read-only check against the real routers. Nothing is typed or submitted.
     */
    internal fun debugProbeModels(onResult: (modelId: String, result: String?) -> Unit) {
        if (!BuildConfig.DEBUG) return
        val view = webView ?: return
        val origin = io.github.engmohamedhosny.routerpage.signin.Origin.of(mainFrame.currentUrl) ?: return
        for (model in app.signInModels.forOrigin(origin.toString())) {
            view.evaluateJavascript(model.probeScript) { onResult(model.id, it) }
        }
    }

    private fun onFinished(view: WebView, finishedUrl: String) {
        val probe = channelProbe ?: return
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
