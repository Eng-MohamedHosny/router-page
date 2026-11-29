package io.github.engmohamedhosny.routerpage.session

import android.net.Uri
import android.os.SystemClock
import android.webkit.HttpAuthHandler
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.proxy.canonicalAuthHost
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.PageEvent
import io.github.engmohamedhosny.routerpage.signin.RouterAddress
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import io.github.engmohamedhosny.routerpage.signin.SearchEnd
import io.github.engmohamedhosny.routerpage.signin.SignInDeps
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.signin.SignInOutcome
import io.github.engmohamedhosny.routerpage.web.ChildWindowRegistry
import io.github.engmohamedhosny.routerpage.web.MainFrameTracker
import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery
import io.github.engmohamedhosny.routerpage.web.RouterClient
import io.github.engmohamedhosny.routerpage.web.RouterError
import io.github.engmohamedhosny.routerpage.web.RouterSignIn
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.Shims
import io.github.engmohamedhosny.routerpage.web.SignInText
import io.github.engmohamedhosny.routerpage.web.WifiBssidSource
import io.github.engmohamedhosny.routerpage.web.redactUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A `window.open` window of a session. */
class Popup(val id: Int, val webView: WebView) {
    var url by mutableStateOf("")
}

/** An HTTP auth challenge of a router, waiting for the user. */
data class AuthChallenge(val host: String, val realm: String)

/**
 * One router window: its WebViews, the one sign-in of the open, the HTTP auth prompt and gate, the
 * page error and the recovery from a dead renderer (plan §5, §7, §16, §18). Both screens use it; the
 * observable properties can be read straight from Compose. Main thread only. Make one with
 * [RouterSessions.create].
 */
class RouterSession internal constructor(
    private val sessions: RouterSessions,
    private val host: RouterSessionHost,
) {
    private val app = sessions.app

    /** What is open; null when nothing is. */
    var target: RouterTarget? by mutableStateOf(null)
        private set

    /** null while nothing is open, while an open waits for its wipe, and after [suspendPage]. */
    var webView: WebView? by mutableStateOf(null)
        private set

    /** Counts the main WebViews, to key a view that shows [webView]. */
    var generation by mutableIntStateOf(0)
        private set

    var pageError: RouterError? by mutableStateOf(null)
        private set

    /** The URL [pageError] is about. */
    var errorUrl: String? = null
        private set

    /** How long the page that failed was waited for. */
    var errorAfterMillis = 0L
        private set

    /** The sign-in question on screen; answer it with [answer]. */
    var question: SignInEvent.AskConfirmation? by mutableStateOf(null)
        private set

    var authChallenge: AuthChallenge? by mutableStateOf(null)
        private set

    val popups = mutableStateListOf<Popup>()

    /** The main frame's URL as it is known now. */
    val currentUrl: String? get() = frame.currentUrl

    private var frame = MainFrameTracker()
    private var crashRecovery = RenderCrashRecovery()
    private var signIn: RouterSignIn? = null

    /** This open already asked or sent something: a reload of it makes no second attempt. */
    private var signInUsed = false
    private var authHandler: HttpAuthHandler? = null

    /** The hosts this open answered an HTTP auth challenge of, armed at the proxy (plan §18). */
    private val armedHosts = HashSet<String>()
    private var remember: PendingRemember? = null
    private var openJob: Job? = null
    private var loadedAt = 0L
    private val childRegistry = ChildWindowRegistry<Popup>()
    private var nextPopupId = 1
    private val httpsFallback = HttpsFallbackController(
        scope = sessions.scope,
        probe = HttpsFallbackProber(
            scope = app.transport.scope,
            dialer = app.transport.dialer,
            sharedLadder = app.transport.ladder,
        )::probe,
    )

    private class PendingRemember(val user: String, val password: CharArray)

    /** A sign-in question or a 401 waits for the user. */
    val awaitingUser: Boolean get() = question != null || authHandler != null

    /** True while probing port 443 for a one-time automatic HTTPS fallback. */
    val probingHttpsFallback: Boolean get() = httpsFallback.isProbing

    internal fun mayStillSignIn(routerId: String): Boolean =
        signIn != null && target?.routerId == routerId && host.signInMayStillSend()

    // ------------------------------------------------------------------ one open

    /**
     * A new open: the previous one is cancelled at once, then a fresh WebView is wiped and loads
     * [next].
     *
     * @param prepare runs after the previous open is gone and before anything of the new one
     * @param beforeLoad runs with the new WebView just before its first load
     */
    fun open(next: RouterTarget, prepare: () -> Unit = {}, beforeLoad: (WebView) -> Unit = {}) {
        openJob?.cancel()
        httpsFallback.reset()
        endSession()
        // a switch: whatever opens next must be asked for a password again
        releaseAuth()
        destroyWebView()
        dismissError()
        target = next
        signInUsed = false
        crashRecovery = RenderCrashRecovery()
        prepare()
        openJob = sessions.scope.launch {
            if (!sessions.ready()) {
                host.onUnsupportedWebView()
                return@launch
            }
            val view = createMainWebView()
            sessions.wipeBeforeOpen(this@RouterSession, view, next)
            // the credential helper must be registered before the first load
            startSignIn(view, next)
            beforeLoad(view)
            crashRecovery.onLoadRequested(next.url)
            load(view, next.url)
        }
    }

    /** Destroys the WebView but keeps [target], to save memory. [reopen] loads it again. */
    fun suspendPage() {
        openJob?.cancel()
        httpsFallback.cancelProbe()
        endSession()
        destroyWebView()
    }

    /**
     * Loads [address] again after [suspendPage]: the same open, so no wipe, and a sign-in only if
     * none was attempted yet.
     *
     * @param beforeSignIn runs only when this load may still sign in
     * @param loading runs once the load has been asked for
     */
    fun reopen(address: String, beforeSignIn: () -> Unit = {}, loading: () -> Unit = {}) {
        val next = target ?: return
        httpsFallback.cancelProbe()
        dismissError()
        openJob = sessions.scope.launch {
            if (!sessions.ready()) return@launch
            val view = createMainWebView()
            if (!signInUsed) {
                beforeSignIn()
                startSignIn(view, next)
            }
            crashRecovery.onLoadRequested(address)
            load(view, address)
            loading()
        }
    }

    /** Ends the open: nothing is left but the browsing data, which [leave] also removes. */
    fun close() {
        openJob?.cancel()
        httpsFallback.reset()
        endSession()
        releaseAuth()
        destroyWebView()
        dismissError()
        target = null
    }

    /** [close], then wipes what the router left behind. */
    fun leave(wiped: () -> Unit = {}) {
        val left = target
        close()
        if (left != null) sessions.wipeAfterLeave(this, left, wiped)
    }

    private fun load(view: WebView, address: String) {
        RpLog.event("page.load") { "load ${redactUrl(address)}" }
        frame.requested(address)
        loadedAt = SystemClock.elapsedRealtime()
        view.loadUrl(address)
    }

    /** The same open, again: nothing is sent a second time. */
    fun reload() {
        httpsFallback.cancelProbe()
        dismissError()
        webView?.reload()
    }

    /** Loads [address] in the same open ("Try again"). */
    fun loadAgain(address: String) {
        val view = webView ?: return
        httpsFallback.cancelProbe()
        dismissError()
        load(view, address)
    }

    fun goBack() {
        webView?.goBack()
    }

    /** Shows an error of the screen's own, next to the loads' errors. */
    fun fail(error: RouterError, url: String? = null) {
        pageError = error
        errorUrl = url
    }

    fun dismissError() {
        pageError = null
        errorUrl = null
    }

    // ------------------------------------------------------------------ WebViews

    private fun createMainWebView(): WebView {
        val view = RouterWebViews.create(sessions.activity)
        frame = MainFrameTracker()
        view.webViewClient = createClient(isChild = false, tracker = frame)
        view.webChromeClient = createChrome(isChild = false)
        webView = view
        generation++
        host.onWebViewCreated(view, isChild = false)
        return view
    }

    private fun destroyWebView() {
        val old = webView ?: return
        webView = null
        RouterWebViews.destroy(old)
    }

    private fun createChrome(isChild: Boolean) = RouterWebView.Chrome(
        onCreateChildWindow = ::createPopup,
        onCloseChildWindow = ::closePopup,
        onProgress = { view, percent ->
            if (!isChild && view === webView && !httpsFallback.isProbing) host.onProgress(percent)
        },
        onFileChooser = host::chooseFile,
    )

    private fun createClient(isChild: Boolean, tracker: MainFrameTracker): RouterClient = RouterClient(
        transport = app.transport,
        errorFor = app.transport::errorFor,
        onStatus = { if (!isChild) host.onStatus(it) },
        onMainFrameStarted = { view, url ->
            if (isChild) {
                popups.firstOrNull { it.webView === view }?.url = url
            } else if (view === webView) {
                onStarted(url)
            }
        },
        onMainFrameFinished = { view, url -> if (!isChild && view === webView) onFinished(view, url) },
        onExternalLink = { source, uri ->
            if (ExternalLinks.isWeb(uri)) {
                host.onExternalLink(uri)
                // window.open() to an external address: close the empty window behind the question
                if (isChild && source.url.isNullOrEmpty()) closePopup(source)
            }
        },
        onMainFrameError = { view, url, method, error ->
            if (!isChild && view === webView) {
                onMainFrameError(view, url, method, error)
            }
        },
        onRenderProcessGoneCallback = { view, didCrash -> onRenderProcessGone(view, didCrash) },
        onPageStartedFallbackShims = { view -> Shims.injectFallback(sessions.activity.applicationContext, view) },
        frame = tracker,
        onPageEvent = { view, event -> if (view === webView) onPageEvent(view, event) },
        onRouterAuth = ::onRouterAuth,
        onScaleChangedCallback = { view, old, new -> if (view === webView) host.onScaleChanged(view, old, new) },
    )

    private fun onMainFrameError(view: WebView, url: String, method: String?, error: RouterError) {
        val deferred = httpsFallback.onMainFrameError(
            url = url,
            method = method,
            error = error,
            onFallbackReady = { httpsUrl ->
                if (view === webView) {
                    crashRecovery.onLoadRequested(httpsUrl)
                    host.onHttpsFallback(httpsUrl)
                    load(view, httpsUrl)
                }
            },
            onFallbackFailed = {
                if (view === webView) showMainFrameError(url, error)
            },
        )
        if (!deferred) showMainFrameError(url, error)
    }

    private fun showMainFrameError(url: String, error: RouterError) {
        fail(error, url)
        errorAfterMillis = SystemClock.elapsedRealtime() - loadedAt
        host.onPageError(error)
    }

    private fun onStarted(url: String) {
        httpsFallback.onNavigationStarted(url)
        // onReceivedHttpError may come before onPageStarted of the same failing URL
        if (url != errorUrl) dismissError()
        crashRecovery.onNavigationStarted(url)
        host.onPageStarted(url)
    }

    private fun onFinished(view: WebView, url: String) {
        if (httpsFallback.shouldSuppressFinish(url)) return
        crashRecovery.onPageFinished(url)
        if (pageError == null) saveRemembered()
        host.onPageFinished(view, url)
    }

    private fun onPageEvent(view: WebView, event: PageEvent) {
        if (event is PageEvent.HttpError && event.status >= 400) dropRemembered()
        host.onPageEvent(view, event)
        signIn?.onPageEvent(event)
    }

    private fun onRenderProcessGone(crashed: WebView, didCrash: Boolean) {
        if (crashed !== webView) {
            closePopup(crashed)
            return
        }
        httpsFallback.cancelProbe()
        RpLog.event("render.recover") { "recreating the router WebView after renderer exit (didCrash=$didCrash)" }
        // the reload below is the same open: no second sign-in attempt, so no new orchestrator
        endSession()
        destroyWebView()
        val replacement = createMainWebView()
        val action = crashRecovery.onRenderProcessGone()
        if (action is RenderCrashRecovery.Action.ReloadOnce) {
            dismissError()
            load(replacement, action.url)
        }
        host.onRendererGone(action)
    }

    // ------------------------------------------------------------------ popups

    private fun createPopup(): WebView? {
        if (!childRegistry.canOpen()) {
            RpLog.event("child.cap") { "child window cap (${ChildWindowRegistry.DEFAULT_MAX_OPEN}) reached" }
            return null
        }
        val child = RouterWebViews.create(sessions.activity)
        child.webViewClient = createClient(isChild = true, tracker = MainFrameTracker())
        child.webChromeClient = createChrome(isChild = true)
        val popup = Popup(nextPopupId++, child)
        if (!childRegistry.add(popup)) {
            RouterWebViews.destroy(child)
            return null
        }
        host.onWebViewCreated(child, isChild = true)
        popups.add(popup)
        RpLog.event("child.open") { "opened child window count=${childRegistry.count}" }
        host.onPopupOpened()
        return child
    }

    fun closePopup(view: WebView) {
        val removed = childRegistry.removeFirst { it.webView === view } ?: return
        popups.removeAll { it.id == removed.id }
        RouterWebViews.destroy(removed.webView)
        RpLog.event("child.close") { "closed child window remaining=${childRegistry.count}" }
    }

    private fun closeAllPopups() {
        val all = childRegistry.drainAll()
        popups.clear()
        all.forEach { RouterWebViews.destroy(it.webView) }
    }

    // ------------------------------------------------------------------ sign-in

    private fun startSignIn(view: WebView, next: RouterTarget) {
        val router = next.routerId?.let(app.signInStorage.routers::get)
        val address = router?.parsedAddress
        val start = when {
            router == null || address == null -> SignInStart.NoSavedRouter
            // at most one automatic sign-in in flight per router: some lock out after three tries
            sessions.signingInElsewhere(this, router.id) -> SignInStart.BusyElsewhere
            else -> {
                signIn = createSignIn(router.id, view, address)
                SignInStart.Armed(router.hasPassword)
            }
        }
        host.onSignInStarted(start)
    }

    private fun createSignIn(routerId: String, view: WebView, address: RouterAddress): RouterSignIn {
        var created: RouterSignIn? = null
        // whatever a replaced sign-in still says is dropped
        fun current() = created != null && created === signIn
        val models = app.signInModels
        val session = RouterSignIn(routerId, view, frame, address, models.submitFunctions, sessions.scope) { page ->
            SignInDeps(
                routers = app.signInStorage.routers,
                vault = app.signInStorage.vault,
                models = models,
                page = page,
                certs = app.transport.upstreamCerts,
                pin = sessions.pin,
                events = { event -> if (current()) onSignInEvent(event) },
                clock = SystemClock::elapsedRealtime,
                bssid = WifiBssidSource(app),
                askBeforeSavedSignIn = host::askBeforeSavedSignIn,
                log = { line -> RpLog.event("signin.step") { line } },
                searchEnded = { end: SearchEnd -> if (current()) host.onSearchEnded(end) },
            )
        }
        created = session
        return session
    }

    private fun onSignInEvent(event: SignInEvent) {
        signInUsed = true
        when (event) {
            is SignInEvent.AskConfirmation -> question = event
            is SignInEvent.SigningIn, is SignInEvent.SignedInAutomatically -> {}
            SignInEvent.NotSupported, SignInEvent.Captcha, SignInEvent.PasswordNeeded, SignInEvent.Busy ->
                question = null

            is SignInEvent.Finished -> {
                question = null
                RpLog.event("signin.${SignInText.word(event.outcome)}") { event.outcome.toString() }
                // the router refused what was sent
                if (event.outcome is SignInOutcome.Failed) disarmRefused()
            }
        }
        host.onSignInEvent(event)
    }

    /**
     * The user's answer to [question].
     *
     * @param beforeReply runs before the engine hears it: it may raise the next question at once
     */
    fun answer(answer: ConfirmAnswer, beforeReply: () -> Unit = {}) {
        val asked = question ?: return
        question = null
        beforeReply()
        asked.answer(answer)
    }

    /** Ends the open's sign-in: no further attempt, no pending question, the helper removed. */
    private fun endSession() {
        val ending = signIn
        signIn = null
        question = null
        authChallenge = null
        authHandler?.cancel()
        authHandler = null
        dropRemembered()
        ending?.close()
        host.onSessionEnded()
        closeAllPopups()
    }

    // ------------------------------------------------------------------ HTTP auth

    private fun onRouterAuth(view: WebView, handler: HttpAuthHandler, authHost: String, realm: String) {
        // before any answer: from here on this host gets only what a session armed
        app.transport.httpAuth.challenged(authHost)
        // popups get no sign-in, and a prompt would sit hidden behind them
        if (view !== webView) return handler.cancel()
        val current = signIn
        if (current == null) {
            askManually(handler, authHost, realm)
        } else {
            current.onHttpAuth(handler, authHost, realm, answering = { armAuth(authHost) }) {
                askManually(handler, authHost, realm)
            }
        }
    }

    private fun askManually(handler: HttpAuthHandler, authHost: String, realm: String) {
        // one prompt at a time, and none over the sign-in question
        if (authHandler != null || question != null) return handler.cancel()
        // asked again: whatever was answered before was refused, so it is not saved nor sent
        dropRemembered()
        if (armedHosts.remove(canonicalAuthHost(authHost))) app.transport.httpAuth.disarm(authHost)
        authHandler = handler
        authChallenge = AuthChallenge(authHost, realm)
        host.onManualAuth()
    }

    /**
     * The user's own answer to [authChallenge]. With [rememberIt] it is saved for this router, but
     * only once the router has accepted it.
     */
    fun submitAuth(user: String, password: String, rememberIt: Boolean = false) {
        val handler = authHandler ?: return
        val challenge = authChallenge ?: return
        authHandler = null
        authChallenge = null
        if (rememberIt && password.isNotEmpty()) remember = PendingRemember(user, password.toCharArray())
        armAuth(challenge.host)
        handler.proceed(user, password)
    }

    fun cancelAuth() {
        val handler = authHandler ?: return
        authHandler = null
        authChallenge = null
        handler.cancel()
    }

    // ------------------------------------------------------------------ the HTTP auth gate

    private fun armAuth(authHost: String) {
        armedHosts.add(canonicalAuthHost(authHost))
        app.transport.httpAuth.arm(authHost)
    }

    private fun disarmRefused() {
        armedHosts.forEach(app.transport.httpAuth::disarm)
        armedHosts.clear()
    }

    /**
     * Leaving the open router (closed, or another one opened): its hosts are disarmed and their
     * connections dropped, unless another session has the same router open.
     */
    private fun releaseAuth() {
        val leaving = target ?: return
        val hosts = armedHosts + canonicalAuthHost(hostOf(leaving.url))
        armedHosts.clear()
        if (!sessions.sharesAuth(this, leaving)) hosts.forEach(app.transport.httpAuth::disarm)
    }

    // ------------------------------------------------------------------ "remember for this router"

    private fun saveRemembered() {
        val pending = remember ?: return
        if (authHandler != null) return
        remember = null
        try {
            val next = target ?: return
            val routers = app.signInStorage.routers
            val existing = next.routerId?.let(routers::get)
            val result = if (existing == null) {
                val address = displayAddress(next.url)
                routers.add(address, address, pending.user, pending.password)
            } else {
                routers.update(existing.id, existing.name, existing.address, pending.user, pending.password)
            }
            if (result is SaveResult.Saved) {
                // later opens of this session are of the saved router; this one sends nothing more
                signInUsed = true
                target = next.copy(routerId = result.router.id)
            }
            host.onRemembered(result is SaveResult.Saved)
        } finally {
            pending.password.fill('\u0000')
        }
    }

    private fun dropRemembered() {
        remember?.password?.fill('\u0000')
        remember = null
    }
}
