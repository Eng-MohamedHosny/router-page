package io.github.engmohamedhosny.routerpage.ui.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.engmohamedhosny.routerpage.App
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.discovery.TlsSummary
import io.github.engmohamedhosny.routerpage.downloads.DownloadRequest
import io.github.engmohamedhosny.routerpage.downloads.RouterDownloader
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.PageDriver
import io.github.engmohamedhosny.routerpage.signin.PageEvent
import io.github.engmohamedhosny.routerpage.signin.PinControl
import io.github.engmohamedhosny.routerpage.signin.RouterAddress
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import io.github.engmohamedhosny.routerpage.signin.SignInDeps
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a tab needs from the app around it. */
interface TabEnvironment {
    val activity: Activity
    val app: App
    val scope: CoroutineScope

    /** The in-flight certificate pin, shared by all tabs. */
    val pin: PinControl

    /** The startup wipe is done and the WebView goes through the proxy. False: WebView too old. */
    suspend fun sessionReady(): Boolean

    /** Wipes what must not reach the next router, without logging the other tabs out. */
    suspend fun wipeBeforeOpen(tab: BrowserTab, view: WebView, next: TabTarget)

    /** Another tab is signing in to this saved router right now. */
    fun signingInElsewhere(tab: BrowserTab, routerId: String): Boolean

    fun askBeforeSavedSignIn(): Boolean

    suspend fun tlsDetails(url: String): TlsSummary?

    fun toast(toast: RouterToast, routerId: String?)

    fun message(textRes: Int, warn: Boolean = true)

    /** The saved routers changed (a sign-in learned or saved something). */
    fun routersChanged()

    fun pageOpened(tab: BrowserTab, url: String)

    fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean

    val scrollThresholdPx: Int

    /** Debug builds only; never a secret. */
    fun trace(line: String)
}

/** A `window.open` window of one tab. */
class Popup(val id: Int, val webView: WebView) {
    var url by mutableStateOf("")
}

/**
 * One tab's router: its WebView, the one sign-in of the open, and everything the screens show about
 * it. Main thread only. A tab without a [target] is a start page and owns nothing.
 */
class BrowserTab(val id: Int, private val env: TabEnvironment) {

    var target: TabTarget? by mutableStateOf(null)
        private set

    /** null for a start page, while a router is being opened, and after [discard]. */
    var webView: WebView? by mutableStateOf(null)
        private set

    /** The main frame's URL (the requested one until the page starts). */
    var url by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var progress by mutableIntStateOf(100)
        private set
    var pageError by mutableStateOf<RouterError?>(null)
        private set

    /** How long the page that failed was waited for. */
    var errorAfterSeconds by mutableIntStateOf(0)
        private set

    /** False while the "router wakes up" screen covers the page. */
    var pageShown by mutableStateOf(false)
        private set
    var facts by mutableStateOf(LoadingFacts(""))
        private set
    var tls by mutableStateOf<TlsSummary?>(null)
        private set
    var signedInUser by mutableStateOf<String?>(null)
        private set

    /** The log wording of this open's sign-in outcome, for the diagnostics. */
    var signInOutcome by mutableStateOf<String?>(null)
        private set
    var stripClosed by mutableStateOf(false)
    var barVisible by mutableStateOf(true)
        private set
    var showReloaded by mutableStateOf(false)
    var question by mutableStateOf<SignInEvent.AskConfirmation?>(null)
        private set
    var auth by mutableStateOf<HttpAuthUiState?>(null)
    var externalLink by mutableStateOf<Uri?>(null)
    var download by mutableStateOf<DownloadRequest?>(null)
    val popups = mutableStateListOf<Popup>()

    /** Find on page: null when closed. */
    var findQuery by mutableStateOf<String?>(null)
        private set
    var findActive by mutableIntStateOf(0)
        private set
    var findTotal by mutableIntStateOf(0)
        private set
    var zoom by mutableIntStateOf(100)
        private set
    var thumbnail by mutableStateOf<ImageBitmap?>(null)
        private set
    var canGoBack by mutableStateOf(false)
        private set

    /** The WebView was destroyed to save memory; [restore] reloads it. */
    var discarded by mutableStateOf(false)
        private set

    private var tracker = MainFrameTracker()
    private var crashRecovery = RenderCrashRecovery()
    private var signIn: RouterSignIn? = null

    /** This open already asked or sent something: a reload of it makes no second attempt. */
    private var signInUsed = false
    private var openedAt = 0L
    private var loadedAt = 0L
    private var challenge: HttpAuthHandler? = null
    private var remember: PendingRemember? = null
    private var errorUrl: String? = null
    private var everLoaded = false
    private var openJob: Job? = null
    private var searchJob: Job? = null
    private var deadlineJob: Job? = null

    /** What the engine is doing with the page, seen from outside: calls in flight and the last one. */
    private var driverCalls = 0
    private var driverAt = 0L
    private val scrollPolicy = ScrollBarPolicy(env.scrollThresholdPx)
    private val childRegistry = ChildWindowRegistry<Popup>()
    private var nextPopupId = 1

    private class PendingRemember(val user: String, val password: CharArray)

    /** A sign-in question, a credential in flight or a 401: this tab must not be discarded. */
    val busy: Boolean
        get() = question != null || challenge != null || facts.signInPhase == SignInPhase.InProgress

    /** Whether this tab may still send the saved sign-in of [routerId]. */
    fun signingIn(routerId: String): Boolean {
        if (signIn == null || target?.routerId != routerId) return false
        return when (facts.signInPhase) {
            SignInPhase.Asking, SignInPhase.InProgress -> true
            SignInPhase.Waiting -> SystemClock.elapsedRealtime() - openedAt < SIGN_IN_WINDOW_MS
            SignInPhase.None, SignInPhase.Done -> false
        }
    }

    // ------------------------------------------------------------------ one open

    /** A new open: the previous one is cancelled at once, then a fresh WebView loads [next]. */
    fun open(next: TabTarget) {
        openJob?.cancel()
        endSession()
        destroyWebView()
        resetPage()
        target = next
        url = next.url
        signInUsed = false
        openedAt = SystemClock.elapsedRealtime()
        crashRecovery = RenderCrashRecovery()
        facts = factsFor(next)
        openJob = env.scope.launch {
            if (!env.sessionReady()) {
                pageError = RouterError(WEBVIEW_TOO_OLD, "")
                pageShown = true
                return@launch
            }
            val view = createMainWebView()
            env.wipeBeforeOpen(this@BrowserTab, view, next)
            // the credential helper must be registered before the first load
            startSignIn(view, next)
            crashRecovery.onLoadRequested(next.url)
            load(view, next.url)
        }
    }

    private fun factsFor(next: TabTarget): LoadingFacts {
        val router = next.routerId?.let(env.app.signInStorage.routers::get)
        return LoadingFacts(
            address = Addresses.display(next.url),
            https = next.url.startsWith("https://", true),
            signInUser = router?.takeIf { it.hasPassword }?.user?.takeIf { it.isNotEmpty() },
        )
    }

    private fun startSignIn(view: WebView, next: TabTarget) {
        val router = next.routerId?.let(env.app.signInStorage.routers::get) ?: return
        val address = router.parsedAddress ?: return
        // at most one automatic sign-in in flight per router: some lock out after three tries
        if (env.signingInElsewhere(this, router.id)) {
            facts = facts.copy(signInUser = null, signInPhase = SignInPhase.None)
            return
        }
        signIn = createSignIn(router.id, view, address)
        if (router.hasPassword) facts = facts.copy(signInPhase = SignInPhase.Waiting)
    }

    private fun createSignIn(routerId: String, view: WebView, address: RouterAddress): RouterSignIn {
        var created: RouterSignIn? = null
        val app = env.app
        val models = app.signInModels
        val session = RouterSignIn(routerId, view, tracker, address, models.submitFunctions, env.scope) { page ->
            SignInDeps(
                routers = app.signInStorage.routers,
                vault = app.signInStorage.vault,
                models = models,
                page = WatchedDriver(page),
                certs = app.transport.upstreamCerts,
                pin = env.pin,
                // an event of a session that was replaced is dropped
                events = { event -> if (created != null && created === signIn) onSignInEvent(event) },
                clock = SystemClock::elapsedRealtime,
                bssid = WifiBssidSource(app),
                askBeforeSavedSignIn = env::askBeforeSavedSignIn,
                log = { line -> RpLog.event("signin.step") { line } },
            )
        }
        created = session
        return session
    }

    /** Passes everything on, and notes when the engine last touched the page. */
    private inner class WatchedDriver(private val page: PageDriver) : PageDriver by page {
        override fun currentOrigin(): String? {
            driverAt = SystemClock.elapsedRealtime()
            return page.currentOrigin()
        }

        override suspend fun evaluate(script: String): String? {
            driverCalls++
            try {
                return page.evaluate(script)
            } finally {
                driverCalls--
                driverAt = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun load(view: WebView, address: String) {
        RpLog.event("page.load") { "load ${redactUrl(address)}" }
        tracker.requested(address)
        loadedAt = SystemClock.elapsedRealtime()
        view.loadUrl(address)
    }

    /** The same open, again: nothing is sent a second time. */
    fun reload() {
        val view = webView ?: return restore()
        pageError = null
        errorUrl = null
        view.reload()
    }

    /** "Try again" of the error page: the same open when there is one. */
    fun retry() {
        val next = target ?: return
        val view = webView
        if (view == null) return open(next)
        val address = errorUrl ?: url.ifEmpty { next.url }
        pageError = null
        errorUrl = null
        if (!everLoaded) {
            pageShown = false
            facts = facts.copy(pageStarted = false, pageFinished = false)
        }
        load(view, address)
    }

    /** Leaves the router: the tab is a start page again. */
    fun close() {
        openJob?.cancel()
        endSession()
        destroyWebView()
        resetPage()
        target = null
        url = ""
        facts = LoadingFacts("")
    }

    // ------------------------------------------------------------------ memory

    /** Destroys the WebView of a background tab; the tab keeps its place. */
    fun discard() {
        if (webView == null || busy) return
        openJob?.cancel()
        endSession()
        destroyWebView()
        discarded = true
    }

    /** Reloads a discarded tab: the same open, so a sign-in only if none was attempted yet. */
    fun restore() {
        val next = target ?: return
        if (!discarded) return
        discarded = false
        val last = url.ifEmpty { next.url }
        openedAt = SystemClock.elapsedRealtime()
        pageError = null
        errorUrl = null
        facts = factsFor(next).copy(signInUser = null)
        pageShown = true
        openJob = env.scope.launch {
            if (!env.sessionReady()) return@launch
            val view = createMainWebView()
            if (!signInUsed) {
                if (next.routerId?.let(env.app.signInStorage.routers::get)?.hasPassword == true) {
                    pageShown = false
                    facts = factsFor(next)
                }
                startSignIn(view, next)
                // another tab is signing in to it: nothing to wait for
                if (facts.signInPhase == SignInPhase.None) pageShown = true
            }
            crashRecovery.onLoadRequested(last)
            load(view, last)
            showReloaded = true
        }
    }

    fun captureThumbnail() {
        val view = webView ?: return
        if (view.width <= 0 || view.height <= 0 || !pageShown || pageError != null) return
        thumbnail = try {
            val scale = THUMB_WIDTH.toFloat() / view.width
            val height = (view.height * scale).toInt().coerceIn(1, THUMB_WIDTH * 4 / 3)
            val bitmap = Bitmap.createBitmap(THUMB_WIDTH, height, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.scale(scale, scale)
            canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
            view.draw(canvas)
            bitmap.asImageBitmap()
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    // ------------------------------------------------------------------ WebViews

    private fun createMainWebView(): WebView {
        val view = RouterWebView.create(env.activity)
        Shims.install(env.activity.applicationContext, view)
        tracker = MainFrameTracker()
        view.webViewClient = createClient(isChild = false, frame = tracker)
        view.webChromeClient = createChrome(isChild = false)
        listenForDownloads(view)
        view.setFindListener { active, total, done ->
            if (done && findQuery != null) {
                findActive = if (total == 0) 0 else active + 1
                findTotal = total
            }
        }
        view.setOnScrollChangeListener { _, _, y, _, oldY ->
            barVisible = scrollPolicy.onScroll(y, oldY, SystemClock.elapsedRealtime())
        }
        scrollPolicy.reset()
        barVisible = true
        zoom = 100
        webView = view
        discarded = false
        return view
    }

    private fun destroyWebView() {
        val old = webView ?: return
        webView = null
        old.setDownloadListener(null)
        RouterWebView.destroySafely(old)
    }

    private fun createChrome(isChild: Boolean) = AppChromeClient(
        onCreateChildWindow = ::createPopup,
        onCloseChildWindow = ::closePopup,
        onProgress = { view, value -> if (!isChild && view === webView) onProgress(value) },
        onFileChooser = env::chooseFile,
    )

    private fun onProgress(value: Int) {
        progress = value
        // one stalled picture must not keep a page that is all there behind the loading screen
        if (!pageShown && value >= MOSTLY_LOADED) {
            startDeadline(if (facts.signInPhase == SignInPhase.None) SLOW_PAGE_MS else SIGN_IN_COVER_MS)
        }
    }

    private fun listenForDownloads(view: WebView) {
        view.setDownloadListener { address, userAgent, disposition, mimeType, length ->
            // a download is not a page: never leave the loading screen up for it
            pageShown = true
            if (RouterDownloader.parseUrl(address) == null) {
                env.message(R.string.app_download_unsupported)
                return@setDownloadListener
            }
            download = DownloadRequest(
                url = address,
                userAgent = userAgent,
                contentDisposition = disposition,
                mimeType = mimeType,
                contentLength = length,
                cookie = CookieManager.getInstance().getCookie(address),
                referer = view.url,
            )
        }
    }

    private fun createClient(isChild: Boolean, frame: MainFrameTracker): RouterClient = RouterClient(
        transport = env.app.transport,
        errorFor = env.app.transport::errorFor,
        onStatus = {},
        onMainFrameStarted = { view, startedUrl ->
            if (isChild) {
                popups.firstOrNull { it.webView === view }?.url = startedUrl
            } else {
                onStarted(startedUrl)
            }
        },
        onMainFrameFinished = { view, finishedUrl ->
            if (!isChild && view === webView) onFinished(view, finishedUrl)
        },
        onExternalLink = { source, uri ->
            val scheme = uri.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") {
                externalLink = uri
                // window.open() to an external address: close the empty window behind the dialog
                if (isChild && source.url.isNullOrEmpty()) closePopup(source)
            }
        },
        onMainFrameError = { view, failedUrl, error ->
            if (!isChild && view === webView) {
                pageError = error
                errorUrl = failedUrl
                errorAfterSeconds = ((SystemClock.elapsedRealtime() - loadedAt) / 1000).toInt().coerceAtLeast(1)
                findClose()
                pageShown = true
                env.trace("error:${error.code}")
            }
        },
        onRenderProcessGoneCallback = { view, didCrash -> onRenderProcessGone(view, didCrash) },
        onPageStartedFallbackShims = { view -> Shims.injectFallback(env.activity.applicationContext, view) },
        frame = frame,
        onPageEvent = { view, event -> onPageEvent(view, event) },
        onRouterAuth = ::onRouterAuth,
    )

    private fun onStarted(startedUrl: String) {
        // onReceivedHttpError may come before onPageStarted of the same failing URL
        if (startedUrl != errorUrl) {
            pageError = null
            errorUrl = null
        }
        crashRecovery.onNavigationStarted(startedUrl)
        if (startedUrl == "about:blank") return
        url = startedUrl
        val https = startedUrl.startsWith("https://", true)
        facts = facts.copy(https = https, pageStarted = true, pageFinished = false)
        findClose()
        if (https) {
            env.scope.launch {
                val details = env.tlsDetails(startedUrl) ?: return@launch
                if (Addresses.display(url) != Addresses.display(startedUrl)) return@launch
                tls = details
                facts = facts.copy(tlsVersion = shortTlsVersion(details.version))
            }
        }
    }

    private fun onFinished(view: WebView, finishedUrl: String) {
        crashRecovery.onPageFinished(finishedUrl)
        title = view.title.orEmpty()
        canGoBack = view.canGoBack()
        facts = facts.copy(pageStarted = true, pageFinished = true)
        if (pageError != null) return
        everLoaded = true
        saveRemembered()
        env.pageOpened(this, finishedUrl)
        if (facts.signInPhase == SignInPhase.Waiting) {
            startDeadline(SIGN_IN_COVER_MS)
            watchSearch()
        }
        reveal()
    }

    private fun onPageEvent(view: WebView, event: PageEvent) {
        if (view !== webView) return
        if (event is PageEvent.HttpError && event.status >= 400) dropRemembered()
        if (event is PageEvent.HistoryChanged) {
            canGoBack = view.canGoBack()
            if (event.url != "about:blank") url = event.url
        }
        signIn?.onPageEvent(event)
    }

    /** Takes the loading screen down when [mayReveal] says so. */
    private fun reveal(searchOver: Boolean = false, timedOut: Boolean = false) {
        if (pageShown || !mayReveal(facts.signInPhase, facts.pageFinished, searchOver, timedOut)) return
        show()
    }

    private fun show() {
        env.trace("shown:${facts.signInPhase}")
        pageShown = true
        searchJob?.cancel()
        deadlineJob?.cancel()
    }

    /**
     * The engine says nothing when it finds no form to fill (already signed in, or a page without a
     * password box). It is over once it has left the page alone for a while.
     */
    private fun watchSearch() {
        if (searchJob?.isActive == true) return
        driverAt = SystemClock.elapsedRealtime()
        searchJob = env.scope.launch {
            while (!pageShown && facts.signInPhase == SignInPhase.Waiting) {
                delay(SEARCH_POLL_MS)
                val idle = driverCalls == 0 && SystemClock.elapsedRealtime() - driverAt > SEARCH_IDLE_MS
                reveal(searchOver = idle)
            }
        }
    }

    /** The safety timeout: whatever happens, the page is shown after [millis]. */
    private fun startDeadline(millis: Long) {
        if (deadlineJob?.isActive == true) return
        deadlineJob = env.scope.launch {
            delay(millis)
            reveal(timedOut = true)
        }
    }

    private fun restartDeadline() {
        deadlineJob?.cancel()
        startDeadline(SIGN_IN_COVER_MS)
    }

    private fun onRenderProcessGone(crashed: WebView, didCrash: Boolean) {
        if (crashed !== webView) {
            closePopup(crashed)
            return
        }
        RpLog.event("render.recover") { "recreating a tab's WebView after renderer exit (didCrash=$didCrash)" }
        // the reload below is the same open: no second sign-in attempt, so no new orchestrator
        endSession()
        destroyWebView()
        val replacement = createMainWebView()
        pageShown = true
        when (val action = crashRecovery.onRenderProcessGone()) {
            is RenderCrashRecovery.Action.ReloadOnce -> {
                pageError = null
                errorUrl = null
                load(replacement, action.url)
            }

            RenderCrashRecovery.Action.Exhausted, RenderCrashRecovery.Action.NoUrl -> {
                pageError = RouterError(RENDER_GONE, "")
                errorUrl = url
            }
        }
    }

    /** Ends the open's sign-in: no further attempt, no pending question, the helper removed. */
    private fun endSession() {
        val ending = signIn
        signIn = null
        question = null
        auth = null
        challenge?.cancel()
        challenge = null
        searchJob?.cancel()
        deadlineJob?.cancel()
        dropRemembered()
        ending?.close()
        closeAllPopups()
        download = null
        externalLink = null
        findQuery = null
    }

    private fun resetPage() {
        title = ""
        progress = 100
        pageError = null
        errorUrl = null
        pageShown = false
        tls = null
        signedInUser = null
        signInOutcome = null
        stripClosed = false
        showReloaded = false
        thumbnail = null
        canGoBack = false
        everLoaded = false
        discarded = false
        scrollPolicy.reset()
        barVisible = true
    }

    // ------------------------------------------------------------------ sign-in

    private fun onSignInEvent(event: SignInEvent) {
        signInUsed = true
        when (event) {
            is SignInEvent.AskConfirmation -> {
                env.trace("ask:${event.request.reason}")
                question = event
                facts = facts.copy(signInPhase = SignInPhase.Asking)
                deadlineJob?.cancel()
            }

            is SignInEvent.SigningIn -> {
                env.trace("signing-in")
                if (facts.signInUser == null && event.user.isNotEmpty()) facts = facts.copy(signInUser = event.user)
                facts = facts.copy(signInPhase = SignInPhase.InProgress)
                // verifying gets the whole time again
                restartDeadline()
            }

            is SignInEvent.SignedInAutomatically -> {
                env.trace("signed-in")
                signedInUser = event.user
            }

            SignInEvent.NotSupported, SignInEvent.Captcha, SignInEvent.PasswordNeeded, SignInEvent.Busy -> {
                env.trace(event.javaClass.simpleName)
                finishSignInStep()
            }

            is SignInEvent.Finished -> {
                env.trace("finished:${event.outcome}")
                RpLog.event("signin.${SignInText.word(event.outcome)}") { event.outcome.toString() }
                signInOutcome = event.outcome.toString()
                env.routersChanged()
                finishSignInStep()
            }
        }
        toastFor(event)?.let { env.toast(it, target?.routerId) }
    }

    private fun finishSignInStep() {
        question = null
        searchJob?.cancel()
        facts = facts.copy(signInPhase = SignInPhase.Done)
        // after a success the signed-in page may still be loading: onFinished reveals it
        reveal()
    }

    /** The user's answer to the sign-in question. */
    fun answer(answer: ConfirmAnswer) {
        val asked = question ?: return
        // cleared first: answering may raise the next question at once
        question = null
        facts = facts.copy(signInPhase = SignInPhase.InProgress)
        restartDeadline()
        asked.answer(answer)
    }

    private fun onRouterAuth(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
        // popups get no sign-in, and a prompt would sit hidden behind them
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
        env.trace("manual-auth")
        // asked again: whatever was typed before was refused, so it is not saved
        dropRemembered()
        challenge = handler
        pageShown = true
        auth = HttpAuthUiState(host = host)
        RpLog.debug { "manual auth for realm of ${realm.length} chars" }
    }

    fun submitAuth() {
        val typed = auth ?: return
        val handler = challenge ?: return
        challenge = null
        auth = null
        if (typed.remember && typed.password.isNotEmpty()) {
            remember = PendingRemember(typed.user, typed.password.toCharArray())
        }
        handler.proceed(typed.user, typed.password)
    }

    fun cancelAuth() {
        val handler = challenge ?: return
        challenge = null
        auth = null
        handler.cancel()
    }

    /** "Remember for this router": stored only once the router accepted it. */
    private fun saveRemembered() {
        val pending = remember ?: return
        if (challenge != null) return
        remember = null
        try {
            val next = target ?: return
            val routers = env.app.signInStorage.routers
            val existing = next.routerId?.let(routers::get)
            val result = if (existing == null) {
                val address = Addresses.display(next.url)
                routers.add(address, address, pending.user, pending.password)
            } else {
                routers.update(existing.id, existing.name, existing.address, pending.user, pending.password)
            }
            if (result is SaveResult.Saved) {
                // later opens of this tab are of the saved router; this one sends nothing more
                signInUsed = true
                target = next.copy(routerId = result.router.id)
                env.routersChanged()
            } else {
                env.message(R.string.app_not_stored)
            }
        } finally {
            pending.password.fill('\u0000')
        }
    }

    private fun dropRemembered() {
        remember?.password?.fill('\u0000')
        remember = null
    }

    // ------------------------------------------------------------------ popups

    private fun createPopup(): WebView? {
        if (!childRegistry.canOpen()) {
            RpLog.event("child.cap") { "child window cap (${ChildWindowRegistry.DEFAULT_MAX_OPEN}) reached" }
            return null
        }
        val child = RouterWebView.create(env.activity)
        Shims.install(env.activity.applicationContext, child)
        child.webViewClient = createClient(isChild = true, frame = MainFrameTracker())
        child.webChromeClient = createChrome(isChild = true)
        listenForDownloads(child)
        val popup = Popup(nextPopupId++, child)
        if (!childRegistry.add(popup)) {
            RouterWebView.destroySafely(child)
            return null
        }
        popups.add(popup)
        pageShown = true
        return child
    }

    fun closePopup(view: WebView) {
        val removed = childRegistry.removeFirst { it.webView === view } ?: return
        popups.removeAll { it.id == removed.id }
        RouterWebView.destroySafely(removed.webView)
    }

    private fun closeAllPopups() {
        val all = childRegistry.drainAll()
        popups.clear()
        all.forEach { RouterWebView.destroySafely(it.webView) }
    }

    // ------------------------------------------------------------------ page tools

    fun findOpen() {
        if (webView != null && findQuery == null) {
            findQuery = ""
            findActive = 0
            findTotal = 0
        }
    }

    fun find(query: String) {
        val view = webView ?: return
        findQuery = query
        if (query.isEmpty()) {
            view.clearMatches()
            findActive = 0
            findTotal = 0
        } else {
            view.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        if (findTotal > 0) webView?.findNext(forward)
    }

    fun findClose() {
        if (findQuery == null) return
        findQuery = null
        webView?.clearMatches()
    }

    fun zoomStep(up: Boolean) {
        val view = webView ?: return
        val (next, factor) = Zoom.step(zoom, up)
        if (next == zoom) return
        view.zoomBy(factor.coerceIn(0.1f, 10f))
        zoom = next
    }

    fun goBack() {
        webView?.goBack()
    }

    companion object {
        /** Error codes of the app itself, next to the proxy's. */
        const val WEBVIEW_TOO_OLD = "webview-too-old"
        const val RENDER_GONE = "render-gone"

        /** The engine looks for a login form for about 2.5 s. */
        private const val SIGN_IN_WINDOW_MS = 25_000L

        /** The longest a saved router's page stays covered (the SPA verify limit). */
        private const val SIGN_IN_COVER_MS = 20_000L
        private const val SEARCH_POLL_MS = 200L

        /** The engine probes every 150 ms while it looks: quiet this long, it has stopped. */
        private const val SEARCH_IDLE_MS = 1_200L
        private const val MOSTLY_LOADED = 80
        private const val SLOW_PAGE_MS = 8_000L
        private const val THUMB_WIDTH = 320
    }
}
