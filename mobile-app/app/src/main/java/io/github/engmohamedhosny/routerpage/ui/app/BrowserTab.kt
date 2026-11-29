package io.github.engmohamedhosny.routerpage.ui.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.engmohamedhosny.routerpage.session.Popup
import io.github.engmohamedhosny.routerpage.session.RouterSession
import io.github.engmohamedhosny.routerpage.session.RouterSessionHost
import io.github.engmohamedhosny.routerpage.session.RouterSessions
import io.github.engmohamedhosny.routerpage.session.SignInStart
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.signin.PageEvent
import io.github.engmohamedhosny.routerpage.signin.SearchEnd
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery
import io.github.engmohamedhosny.routerpage.web.RouterError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a tab needs from the app around it. */
interface TabEnvironment {
    val app: App
    val scope: CoroutineScope

    /** The router sessions of this app window: wipes, pin, one sign-in per router. */
    val sessions: RouterSessions

    fun askBeforeSavedSignIn(): Boolean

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

/**
 * One tab: its [RouterSession] and everything the screens show about it. What may be sent, loaded or
 * kept is the session's; this only presents it. Main thread only. A tab without a [target] is a
 * start page and owns nothing.
 */
class BrowserTab(val id: Int, private val env: TabEnvironment) : RouterSessionHost {

    val session: RouterSession = env.sessions.create(this)

    val target: TabTarget? get() = session.target

    /** null for a start page, while a router is being opened, and after [discard]. */
    val webView: WebView? get() = session.webView

    /** The main frame's URL (the requested one until the page starts). */
    var url by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var progress by mutableIntStateOf(100)
        private set
    val pageError: RouterError? get() = session.pageError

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
    val question: SignInEvent.AskConfirmation? get() = session.question
    var auth by mutableStateOf<HttpAuthUiState?>(null)
    var externalLink by mutableStateOf<Uri?>(null)
    var download by mutableStateOf<DownloadRequest?>(null)
    val popups: List<Popup> get() = session.popups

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

    private var openedAt = 0L
    private var everLoaded = false

    /** The current open has requested its page. */
    private var pageStarted = false

    /** [hold] stopped the open before that. */
    private var openAgain = false

    /** The engine has stopped looking for a login form on this open. */
    private var searchEnded = false
    private var noSearchJob: Job? = null
    private var deadlineJob: Job? = null
    private val scrollPolicy = ScrollBarPolicy(env.scrollThresholdPx)
    private val zoomTracker = ZoomTracker()

    /** A sign-in question, a credential in flight or a 401: this tab must not be discarded. */
    val busy: Boolean
        get() = session.awaitingUser || facts.signInPhase == SignInPhase.InProgress

    /** Whether this tab may still send its saved sign-in. */
    override fun signInMayStillSend(): Boolean = when (facts.signInPhase) {
        SignInPhase.Asking, SignInPhase.InProgress -> true
        SignInPhase.Waiting -> SystemClock.elapsedRealtime() - openedAt < SIGN_IN_WINDOW_MS
        SignInPhase.None, SignInPhase.Done -> false
    }

    // ------------------------------------------------------------------ one open

    /** A new open: the previous one is cancelled at once, then a fresh WebView loads [next]. */
    fun open(next: TabTarget) {
        session.open(
            next,
            prepare = {
                resetPage()
                url = next.url
                openedAt = SystemClock.elapsedRealtime()
                facts = factsFor(next)
            },
        )
    }

    override fun onUnsupportedWebView() {
        session.fail(RouterError(WEBVIEW_TOO_OLD, ""))
        pageShown = true
    }

    private fun factsFor(next: TabTarget): LoadingFacts {
        val router = next.routerId?.let(env.app.signInStorage.routers::get)
        return LoadingFacts(
            address = Addresses.display(next.url),
            https = next.url.startsWith("https://", true),
            signInUser = router?.takeIf { it.hasPassword }?.user?.takeIf { it.isNotEmpty() },
        )
    }

    /** The same open, again: nothing is sent a second time. */
    fun reload() {
        if (webView == null) return restore()
        session.reload()
    }

    /** "Try again" of the error page: the same open when there is one. */
    fun retry() {
        val next = target ?: return
        if (webView == null) return open(next)
        val address = session.errorUrl ?: url.ifEmpty { next.url }
        if (!everLoaded) {
            pageShown = false
            facts = facts.copy(pageStarted = false, pageFinished = false)
        }
        session.loadAgain(address)
    }

    /** The tab is a start page again; what the router left behind stays. */
    fun close() {
        session.close()
        clearTab()
    }

    /** Leaves the router: closes it and wipes its session. */
    fun leave() {
        session.leave()
        clearTab()
    }

    private fun clearTab() {
        resetPage()
        url = ""
        facts = LoadingFacts("")
    }

    // ------------------------------------------------------------------ memory

    /** Destroys the WebView of a background tab; the tab keeps its place. */
    fun discard() {
        if (webView == null || busy) return
        session.suspendPage()
        discarded = true
    }

    /**
     * The tab is being closed but may still come back (undo). While it waits, nothing may be sent
     * or loaded for it: an open that is still loading, signing in or asking is stopped here. A
     * page that is merely shown stays as it is. Closing for good is [leave].
     */
    fun hold() {
        if (target == null || discarded) return
        if (pageStarted && webView != null && !busy && !signInMayStillSend()) return
        // nothing was requested yet: coming back is a whole new open, with its wipe
        openAgain = !pageStarted
        session.suspendPage()
        discarded = true
    }

    /** Reloads a discarded tab: the same open, so a sign-in only if none was attempted yet. */
    fun restore() {
        val next = target ?: return
        if (!discarded) return
        if (openAgain) return open(next)
        discarded = false
        val last = url.ifEmpty { next.url }
        openedAt = SystemClock.elapsedRealtime()
        facts = factsFor(next).copy(signInUser = null)
        pageShown = true
        session.reopen(
            last,
            beforeSignIn = {
                if (next.routerId?.let(env.app.signInStorage.routers::get)?.hasPassword == true) {
                    pageShown = false
                    facts = factsFor(next)
                }
            },
            loading = {
                // another tab is signing in to it: nothing to wait for
                if (facts.signInPhase == SignInPhase.None) pageShown = true
                showReloaded = true
            },
        )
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

    // ------------------------------------------------------------------ the session's WebViews

    override fun onWebViewCreated(view: WebView, isChild: Boolean) {
        listenForDownloads(view)
        if (isChild) return
        view.setFindListener { active, total, done ->
            if (done && findQuery != null) {
                findActive = if (total == 0) 0 else active + 1
                findTotal = total
            }
        }
        view.setOnScrollChangeListener { _, _, y, _, oldY ->
            barVisible = scrollPolicy.onScroll(y, oldY, SystemClock.elapsedRealtime())
        }
        view.setOnTouchListener { touched, _ ->
            zoomTracker.userActed(touched.width)
            false
        }
        scrollPolicy.reset()
        barVisible = true
        zoomTracker.reset()
        zoom = zoomTracker.percent
        discarded = false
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

    override fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean =
        env.chooseFile(callback, params)

    override fun onPopupOpened() {
        pageShown = true
    }

    override fun onExternalLink(uri: Uri) {
        externalLink = uri
    }

    override fun onProgress(percent: Int) {
        progress = percent
        // one stalled picture must not keep a page that is all there behind the loading screen
        if (!pageShown && percent >= MOSTLY_LOADED) {
            startDeadline(if (facts.signInPhase == SignInPhase.None) SLOW_PAGE_MS else SIGN_IN_COVER_MS)
        }
    }

    override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
        zoom = zoomTracker.onScale(oldScale, newScale, view.width)
    }

    override fun onPageStarted(url: String) {
        if (url == "about:blank") return
        this.url = url
        pageStarted = true
        val https = url.startsWith("https://", true)
        facts = facts.copy(https = https, pageStarted = true, pageFinished = false)
        noSearchJob?.cancel()
        findClose()
        zoomTracker.reset()
        zoom = zoomTracker.percent
        readTls(url)
    }

    /** What the proxy negotiated for [pageUrl]: it has, by the time the page starts. */
    private fun readTls(pageUrl: String) {
        if (!pageUrl.startsWith("https://", true)) return
        val origin = Origin.of(pageUrl) ?: return
        val info = env.app.transport.upstreamTls(origin.host, origin.port)
        tls = info?.let { tlsSummary(it) }
        facts = facts.copy(tlsVersion = shortTlsVersion(info?.version))
    }

    override fun onPageFinished(view: WebView, url: String) {
        title = view.title.orEmpty()
        canGoBack = view.canGoBack()
        facts = facts.copy(pageStarted = true, pageFinished = true)
        readTls(url)
        if (pageError != null || session.probingHttpsFallback) return
        everLoaded = true
        env.pageOpened(this, url)
        if (facts.signInPhase == SignInPhase.Waiting) startDeadline(SIGN_IN_COVER_MS)
        reveal()
    }

    override fun onPageEvent(view: WebView, event: PageEvent) {
        if (event is PageEvent.HistoryChanged) {
            canGoBack = view.canGoBack()
            if (event.url != "about:blank") url = event.url
        }
    }

    override fun onPageError(error: RouterError) {
        errorAfterSeconds = (session.errorAfterMillis / 1000).toInt().coerceAtLeast(1)
        findClose()
        pageShown = true
        env.trace("error:${error.code}")
    }

    override fun onHttpsFallback(httpsUrl: String) {
        url = httpsUrl
        facts = facts.copy(https = true, pageStarted = false, pageFinished = false)
        noSearchJob?.cancel()
        deadlineJob?.cancel()
        env.trace("https-fallback")
    }

    override fun onRendererGone(action: RenderCrashRecovery.Action) {
        pageShown = true
        if (action !is RenderCrashRecovery.Action.ReloadOnce) session.fail(RouterError(RENDER_GONE, ""), url)
    }

    override fun onSessionEnded() {
        auth = null
        searchEnded = false
        noSearchJob?.cancel()
        deadlineJob?.cancel()
        download = null
        externalLink = null
        findQuery = null
    }

    private fun resetPage() {
        pageStarted = false
        openAgain = false
        title = ""
        progress = 100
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

    // ------------------------------------------------------------------ the cover

    /** Takes the loading screen down when [mayReveal] says so. */
    private fun reveal(searchOver: Boolean = false, timedOut: Boolean = false) {
        if (pageShown || session.probingHttpsFallback || !mayReveal(facts.signInPhase, facts.pageFinished, searchOver || searchEnded, timedOut)) return
        env.trace("shown:${facts.signInPhase}")
        pageShown = true
        noSearchJob?.cancel()
        deadlineJob?.cancel()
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

    // ------------------------------------------------------------------ sign-in

    override fun askBeforeSavedSignIn(): Boolean = env.askBeforeSavedSignIn()

    override fun onSignInStarted(start: SignInStart) {
        when (start) {
            SignInStart.NoSavedRouter -> {}
            is SignInStart.Armed -> if (start.hasPassword) facts = facts.copy(signInPhase = SignInPhase.Waiting)
            SignInStart.BusyElsewhere -> facts = facts.copy(signInUser = null, signInPhase = SignInPhase.None)
        }
    }

    override fun onSearchEnded(end: SearchEnd) {
        env.trace("search:$end")
        when (end) {
            SearchEnd.SIGNED_IN, SearchEnd.NO_FORM -> {
                searchEnded = true
                reveal()
            }

            // an error page or another host: it may still move on to the router's login page
            SearchEnd.NOT_SEARCHED -> {
                noSearchJob?.cancel()
                noSearchJob = env.scope.launch {
                    delay(NO_SEARCH_GRACE_MS)
                    reveal(searchOver = true)
                }
            }
        }
    }

    override fun onSignInEvent(event: SignInEvent) {
        when (event) {
            is SignInEvent.AskConfirmation -> {
                env.trace("ask:${event.request.reason}")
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
                signInOutcome = event.outcome.toString()
                env.routersChanged()
                finishSignInStep()
            }
        }
        toastFor(event)?.let { env.toast(it, target?.routerId) }
    }

    private fun finishSignInStep() {
        facts = facts.copy(signInPhase = SignInPhase.Done)
        // after a success the signed-in page may still be loading: onPageFinished reveals it
        reveal()
    }

    /** The user's answer to the sign-in question. */
    fun answer(answer: ConfirmAnswer) {
        session.answer(answer) {
            facts = facts.copy(signInPhase = SignInPhase.InProgress)
            restartDeadline()
        }
    }

    // ------------------------------------------------------------------ HTTP auth

    override fun onManualAuth() {
        val challenge = session.authChallenge ?: return
        env.trace("manual-auth")
        pageShown = true
        auth = HttpAuthUiState(host = challenge.host)
        RpLog.debug { "manual auth for realm of ${challenge.realm.length} chars" }
    }

    fun submitAuth() {
        val typed = auth ?: return
        auth = null
        session.submitAuth(typed.user, typed.password, typed.remember)
    }

    fun cancelAuth() {
        auth = null
        session.cancelAuth()
    }

    override fun onRemembered(stored: Boolean) {
        if (stored) env.routersChanged() else env.message(R.string.app_not_stored)
    }

    fun closePopup(view: WebView) = session.closePopup(view)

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
        zoomTracker.userActed(view.width)
        // the number follows what the page reports (onScaleChanged)
        view.zoomBy(factor.coerceIn(0.1f, 10f))
    }

    fun goBack() = session.goBack()

    companion object {
        /** Error codes of the app itself, next to the proxy's. */
        const val WEBVIEW_TOO_OLD = "webview-too-old"
        const val RENDER_GONE = "render-gone"

        /** The engine looks for a login form for about 2.5 s. */
        private const val SIGN_IN_WINDOW_MS = 25_000L

        /** The longest a saved router's page stays covered (the SPA verify limit). */
        private const val SIGN_IN_COVER_MS = 20_000L

        /** How long a page that is not searched may take to move on before it is shown. */
        private const val NO_SEARCH_GRACE_MS = 1_200L
        private const val MOSTLY_LOADED = 80
        private const val SLOW_PAGE_MS = 8_000L
        private const val THUMB_WIDTH = 320
    }
}
