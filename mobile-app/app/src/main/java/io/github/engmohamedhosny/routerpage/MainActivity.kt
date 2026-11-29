package io.github.engmohamedhosny.routerpage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import io.github.engmohamedhosny.routerpage.debug.DeviceReport
import io.github.engmohamedhosny.routerpage.session.DebugSwitches
import io.github.engmohamedhosny.routerpage.session.ExternalLinks
import io.github.engmohamedhosny.routerpage.session.RouterSession
import io.github.engmohamedhosny.routerpage.session.RouterSessionHost
import io.github.engmohamedhosny.routerpage.session.RouterSessions
import io.github.engmohamedhosny.routerpage.session.RouterTarget
import io.github.engmohamedhosny.routerpage.session.SavedRouterEdits
import io.github.engmohamedhosny.routerpage.session.startUrl
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.CredentialChannel
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.ui.ChildWindowUi
import io.github.engmohamedhosny.routerpage.ui.DebugScreen
import io.github.engmohamedhosny.routerpage.ui.ManualAuthUi
import io.github.engmohamedhosny.routerpage.ui.RouterDraft
import io.github.engmohamedhosny.routerpage.ui.RouterRow
import io.github.engmohamedhosny.routerpage.ui.SignInActions
import io.github.engmohamedhosny.routerpage.ui.SignInUi
import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.SignInText

/**
 * The debug screen's activity (the app is [AppActivity]): one [RouterSession] behind a plain screen,
 * which the instrumented sign-in tests drive. Not exported; debug builds add an exported alias,
 * `.DebugActivity`, for `tools/m0-gates.sh`. Debug builds accept test extras (see
 * [applyDebugExtras]); release builds ignore the intent entirely, so no other app can steer them.
 */
class MainActivity : ComponentActivity(), SignInActions, RouterSessionHost {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))


    private val app by lazy { application as App }
    private val transport by lazy { app.transport }
    private val routerRepository by lazy { app.signInStorage.routers }

    private lateinit var sessions: RouterSessions
    private lateinit var session: RouterSession

    /** Editing the open router changes what may be sent: that open ends first. */
    private val edits by lazy {
        SavedRouterEdits(routerRepository, transport.httpAuth::disarm) { id ->
            if (session.target?.routerId == id) closeRouter()
        }
    }

    private var url by mutableStateOf("")
    private var status by mutableStateOf("Starting")
    private var pendingExternalLink by mutableStateOf<Uri?>(null)
    private var channelProbe: CredentialChannel? = null

    // ---- sign-in
    private var routers by mutableStateOf(emptyList<RouterRow>())
    private var showRouterList by mutableStateOf(true)
    private var editor by mutableStateOf<RouterDraft?>(null)
    private var editorError by mutableStateOf<String?>(null)
    private var signInLine by mutableStateOf("")

    /** Debug builds only: what the engine said, for the instrumented tests. Never a secret. */
    internal val signInTrace = ArrayList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)

        // Exclude the Activity window from Autofill / Content Capture before creating any WebView.
        RouterWebView.disableAutofillAndContentCapture(window.decorView)

        sessions = RouterSessions(this, app, lifecycleScope)
        session = sessions.create(this)
        refreshRouters()

        setContent {
            DebugScreen(
                url = url,
                onUrlChange = { url = it },
                onGo = ::go,
                status = status,
                webView = session.webView,
                signIn = SignInUi(
                    routers = routers,
                    showRouters = showRouterList,
                    editor = editor,
                    editorError = editorError,
                    sessionOpen = session.webView != null,
                    line = signInLine,
                    confirm = session.question?.let { SignInText.confirm(it.request) },
                    manualAuth = session.authChallenge?.let { ManualAuthUi(it.host, it.realm) },
                ),
                actions = this,
                webViewKey = session.generation,
                pageError = session.pageError,
                onRetryError = ::retry,
                onDismissError = session::dismissError,
                pendingExternalLink = pendingExternalLink,
                onConfirmExternalLink = ::openExternalLink,
                onDismissExternalLink = { pendingExternalLink = null },
                childWindows = session.popups.map { ChildWindowUi(it.id, it.webView) },
                onCloseChildWindow = session::closePopup,
            )
        }

        sessions.start { proxied ->
            status = if (proxied) "Ready" else "WebView too old: update Android System WebView to open routers."
        }
        if (savedInstanceState == null) applyDebugExtras(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDebugExtras(intent)
    }

    override fun onDestroy() {
        sessions.closeAll()
        super.onDestroy()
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
        open(router.startUrl(), routerId = id)
    }

    private fun open(address: String, routerId: String?, probeOrigins: Set<String>? = null) {
        url = address
        showRouterList = false
        editor = null
        session.open(RouterTarget(address, routerId)) { view ->
            if (probeOrigins != null) channelProbe = CredentialChannel(view).takeIf { it.install(probeOrigins) }
        }
    }

    override fun closeRouter() {
        url = ""
        showRouterList = true
        session.leave { status = "Ready" }
    }

    /** The same open: nothing is sent again. */
    override fun reload() = session.reload()

    private fun retry() {
        val address = session.errorUrl ?: url.trim()
        if (address.isEmpty()) return
        if (session.webView == null) return go()
        session.loadAgain(address)
    }

    private fun openExternalLink(uri: Uri) {
        pendingExternalLink = null
        if (!ExternalLinks.open(uri) { ExternalLinks.start(this, it) }) {
            status = "No browser app found to open external link."
        }
    }

    // ------------------------------------------------------------------ the session

    override fun onStatus(status: String) {
        this.status = status
    }

    override fun onPageFinished(view: WebView, url: String) {
        val probe = channelProbe ?: return
        val origin = originOf(url) ?: return
        probe.handshake(origin) { result -> status = "Channel: $result" }
    }

    override fun onExternalLink(uri: Uri) {
        pendingExternalLink = uri
    }

    override fun onSessionEnded() {
        channelProbe?.remove()
        channelProbe = null
        signInLine = ""
    }

    override fun onRendererGone(action: RenderCrashRecovery.Action) {
        status = when (action) {
            is RenderCrashRecovery.Action.ReloadOnce -> "Page crashed, reloading..."
            RenderCrashRecovery.Action.Exhausted -> "Page crashed; reload did not recover."
            RenderCrashRecovery.Action.NoUrl -> "Page crashed"
        }
    }

    override fun onSignInEvent(event: SignInEvent) {
        trace(event)
        if (event is SignInEvent.AskConfirmation) return
        if (event is SignInEvent.Finished) refreshRouters()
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

    override fun answer(answer: ConfirmAnswer) = session.answer(answer)

    override fun manualSignIn(user: String, password: String) = session.submitAuth(user, password)

    override fun cancelManualSignIn() = session.cancelAuth()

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
        val outcome = edits.save(draft.id, draft.name, draft.address, draft.user, draft.remember, password)
        refreshRouters()
        val result = when (outcome) {
            SavedRouterEdits.Outcome.PasswordMissing -> {
                editorError = "Type the password, or turn off Remember sign-in."
                return
            }

            is SavedRouterEdits.Outcome.Done -> outcome.result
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
    }

    override fun cancelEdit() {
        editor = null
        editorError = null
    }

    override fun forgetSignIn(id: String) {
        edits.forgetSignIn(id)
        refreshRouters()
    }

    override fun deleteRouter(id: String) {
        edits.remove(id)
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
        DebugSwitches.apply(transport, intent, onlyNamed = false)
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
        val view = session.webView ?: return
        val origin = Origin.of(session.currentUrl) ?: return
        for (model in app.signInModels.forOrigin(origin.toString())) {
            view.evaluateJavascript(model.probeScript) { onResult(model.id, it) }
        }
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
