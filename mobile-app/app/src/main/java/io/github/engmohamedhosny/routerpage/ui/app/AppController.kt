package io.github.engmohamedhosny.routerpage.ui.app

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import io.github.engmohamedhosny.routerpage.App
import io.github.engmohamedhosny.routerpage.BuildConfig
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.discovery.ConnectionCheckResult
import io.github.engmohamedhosny.routerpage.discovery.DiscoveryEvent
import io.github.engmohamedhosny.routerpage.discovery.DiscoveryResult
import io.github.engmohamedhosny.routerpage.discovery.Gateways
import io.github.engmohamedhosny.routerpage.discovery.NetworkState
import io.github.engmohamedhosny.routerpage.discovery.ProbeOptions
import io.github.engmohamedhosny.routerpage.discovery.ProbePort
import io.github.engmohamedhosny.routerpage.discovery.Prober
import io.github.engmohamedhosny.routerpage.discovery.TlsSummary
import io.github.engmohamedhosny.routerpage.downloads.DownloadRequest
import io.github.engmohamedhosny.routerpage.downloads.DownloadResult
import io.github.engmohamedhosny.routerpage.downloads.FileUploadHelper
import io.github.engmohamedhosny.routerpage.downloads.RouterDownloader
import io.github.engmohamedhosny.routerpage.downloads.SafSaveHelper
import io.github.engmohamedhosny.routerpage.proxy.ScopeDecision
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.signin.PinControl
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import io.github.engmohamedhosny.routerpage.signin.SavedRouter
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditField
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditMode
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditUiState
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingStep
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingUiState
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RouterMenuAction
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsSection
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.BrowserMenuAction
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashConcept
import java.io.IOException
import java.net.Inet4Address
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** What only an Activity can do. */
interface AppHost {
    /** Starts a picker for a result. False when nothing can handle it. */
    fun pick(intent: Intent, onResult: (resultCode: Int, data: Intent?) -> Unit): Boolean

    /** Starts another app. False when there is none. */
    fun startExternal(intent: Intent): Boolean

    /** Back at the root: out of the app, keeping the tabs. */
    fun leave()
}

class ToastEntry(val id: Int, val toast: RouterToast, val routerId: String?)

/** A downloaded file, offered with "Open". */
data class SavedFile(val uri: Uri, val mimeType: String)

/**
 * The app behind the screens: the tabs, the saved routers, discovery and everything the screens'
 * callbacks do. Lives as long as its Activity. Main thread only.
 */
class AppController(
    override val activity: Activity,
    override val app: App,
    override val scope: CoroutineScope,
    private val host: AppHost,
    val prefs: AppPrefs = AppPrefs(activity),
) : TabEnvironment {

    private val repository = app.signInStorage.routers
    private val network = AppNetwork.of(app)
    private val lowRam =
        (activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true

    val nav = Navigator()

    override val pin: PinControl = SharedPin(app.transport.signInPin)

    override val scrollThresholdPx: Int = (24 * activity.resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ tabs

    var tabs by mutableStateOf(TabsModel.initial(TabsModel.limitFor(lowRam)))
        private set
    private val runtimes = mutableStateMapOf<Int, BrowserTab>()

    val tab: BrowserTab get() = runtime(tabs.selectedId)

    fun runtime(id: Int): BrowserTab = runtimes.getValue(id)

    /** Every tab of the model has its runtime before anything can look for it. */
    private fun applyTabs(model: TabsModel) {
        model.tabs.forEach { if (it.id !in runtimes) runtimes[it.id] = BrowserTab(it.id, this) }
        tabs = model
        runtimes.keys.filter { id -> model.tabs.none { it.id == id } }.forEach { runtimes.remove(it) }
    }

    // ------------------------------------------------------------------ screens' state

    var routers by mutableStateOf(repository.list())
        private set
    val statuses = mutableStateMapOf<String, RouterStatus>()
    var startAddress by mutableStateOf("")
    var routerQuery by mutableStateOf("")
    var routerMenuId by mutableStateOf<String?>(null)
    var editor by mutableStateOf<AddEditUiState?>(null)
    var onboarding by mutableStateOf(OnboardingUiState(selectedRouterIp = "", discoveredRouters = emptyList()))
        private set
    val toasts = mutableStateListOf<ToastEntry>()
    var savedFile by mutableStateOf<SavedFile?>(null)
        private set

    /** Debug builds only: a splash being replayed over the app. */
    var splashPreview by mutableStateOf<SplashConcept?>(null)

    val found = mutableStateListOf<DiscoveryResult>()
    var scanning by mutableStateOf(false)
        private set
    var networkState by mutableStateOf<NetworkState?>(null)
        private set

    private var editorRouterId: String? = null
    private var openAfterSave: String? = null
    private var nextToastId = 1
    private var scanJob: Job? = null
    private var scannedAt = 0L
    private var statusesAt = 0L
    private var savedFileJob: Job? = null
    private var pendingFiles: ValueCallback<Array<Uri>>? = null
    private var downloader: RouterDownloader? = null
    private val wipeLock = Mutex()
    private val tlsCache = HashMap<String, Deferred<TlsSummary?>>()
    private var ready: Deferred<Boolean>? = null

    init {
        applyTabs(tabs)
    }

    /**
     * Before anything loads: the previous run's session is gone, and the WebView is routed through
     * the proxy (plan §3.1, §5).
     */
    fun start() {
        ready = scope.async {
            wipeLock.withLock { Wipes.everything(activity, null) }
            app.transport.ready.await()
        }
    }

    fun destroy() {
        scanJob?.cancel()
        pendingFiles?.onReceiveValue(null)
        pendingFiles = null
        runtimes.values.forEach { it.close() }
        downloader?.close()
        editor = null
    }

    var directDial: Boolean
        get() = network.direct
        set(value) {
            network.direct = value
            app.transport.directDial = value
        }

    // ------------------------------------------------------------------ TabEnvironment

    override suspend fun sessionReady(): Boolean = ready?.await() ?: false

    override suspend fun wipeBeforeOpen(tab: BrowserTab, view: WebView, next: TabTarget) {
        Origin.of(next.url)?.let { tlsCache.remove("${it.host}:${it.port}") }
        wipeLock.withLock {
            when (wipeBeforeOpening(next, targetsBut(tab))) {
                WipeScope.Everything -> Wipes.everything(activity, view)
                WipeScope.Host -> Wipes.host(hostOf(next.url))
                WipeScope.Nothing -> {}
            }
        }
    }

    private fun wipeAfter(left: TabTarget, leaving: BrowserTab) {
        scope.launch {
            wipeLock.withLock {
                // decided under the lock: another router may have been opened meanwhile
                when (wipeAfterLeaving(left, targetsBut(leaving))) {
                    WipeScope.Everything -> Wipes.everything(activity, null)
                    WipeScope.Host -> Wipes.host(hostOf(left.url))
                    WipeScope.Nothing -> {}
                }
            }
        }
    }

    private fun targetsBut(tab: BrowserTab): List<TabTarget> =
        runtimes.values.filter { it !== tab }.mapNotNull { it.target }

    override fun signingInElsewhere(tab: BrowserTab, routerId: String): Boolean =
        runtimes.values.any { it !== tab && it.signingIn(routerId) }

    override fun askBeforeSavedSignIn(): Boolean = prefs.askBeforeSavedSignIn

    /**
     * What the router's TLS looks like. A handshake of its own: `RouterTransport` does not expose
     * what the proxy negotiated (see the notes).
     */
    override suspend fun tlsDetails(url: String): TlsSummary? {
        val origin = Origin.of(url) ?: return null
        val key = "${origin.host}:${origin.port}"
        // one handshake per router, however many pages start meanwhile
        val probe = tlsCache.getOrPut(key) {
            scope.async(Dispatchers.IO) {
                val decision = app.transport.scope.check(origin.host)
                val address = (decision as? ScopeDecision.Allowed)?.address ?: return@async null
                Prober(network, network, portsFor = { _, _ -> listOf(ProbePort(origin.port, true)) })
                    .probe(listOf(address), ProbeOptions(connectTimeoutMillis = 3_000, readTimeoutMillis = 4_000))
                    .firstOrNull()
                    ?.tls
            }
        }
        val summary = probe.await()
        if (summary == null && tlsCache[key] === probe) tlsCache.remove(key)
        return summary
    }

    override fun toast(toast: RouterToast, routerId: String?) {
        if (toasts.any { it.toast == toast }) return
        val entry = ToastEntry(nextToastId++, toast, routerId)
        toasts.add(entry)
        while (toasts.size > MAX_TOASTS) toasts.removeAt(0)
        scope.launch {
            delay(if (toast == RouterToast.WrongPassword) LONG_TOAST_MS else TOAST_MS)
            toasts.remove(entry)
        }
    }

    fun message(text: String, warn: Boolean = false) = toast(RouterToast.Message(text, warn), null)

    override fun message(textRes: Int, warn: Boolean) = message(text(textRes), warn)

    private fun text(id: Int, vararg args: Any): String = activity.getString(id, *args)

    override fun routersChanged() {
        routers = repository.list()
    }

    override fun pageOpened(tab: BrowserTab, url: String) {
        if (Origin.of(url) != null) prefs.recordOpened(Addresses.display(url))
    }

    override fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        // an unanswered callback wedges the page's file input
        pendingFiles?.onReceiveValue(null)
        pendingFiles = callback
        val started = host.pick(FileUploadHelper.createOpenDocumentIntent(params)) { code, data ->
            pendingFiles?.onReceiveValue(FileUploadHelper.parseResult(code, data))
            pendingFiles = null
        }
        if (!started) pendingFiles = null
        return started
    }

    override fun trace(line: String) {
        RpLog.debug { "app: $line" }
    }

    // ------------------------------------------------------------------ opening

    /** What the start page's field, a chip or a found router opens: no saved sign-in. */
    fun openTyped(input: String) {
        val url = Addresses.toUrl(input)
        if (url == null) {
            message(R.string.app_not_an_address)
            return
        }
        startAddress = ""
        openInCurrent(TabTarget(url))
    }

    fun openSaved(id: String, newTab: Boolean = false) {
        val router = repository.get(id) ?: return
        val target = TabTarget(Addresses.savedUrl(router), id)
        if (newTab) openInNewTab(target) else openInCurrent(target)
    }

    private fun openInCurrent(target: TabTarget) {
        nav.toBrowser()
        routerMenuId = null
        val current = tab
        applyTabs(tabs.setTarget(current.id, target))
        current.open(target)
        trimLive()
    }

    private fun openInNewTab(target: TabTarget) {
        routerMenuId = null
        keepThumbnail()
        val next = tabs.newTab(target)
        if (next == null) {
            nav.push(AppScreen.Tabs)
            return
        }
        applyTabs(next)
        nav.toBrowser()
        tab.open(target)
        trimLive()
    }

    /** A picture of the page being left, for the tab switcher. */
    private fun keepThumbnail() {
        if (nav.current == AppScreen.Browser && !lowRam) tab.captureThumbnail()
    }

    fun newTab() {
        keepThumbnail()
        val next = tabs.newTab()
        startAddress = ""
        if (next == null) {
            nav.push(AppScreen.Tabs)
            return
        }
        applyTabs(next)
        nav.toBrowser()
    }

    fun showTabs() {
        keepThumbnail()
        nav.push(AppScreen.Tabs)
    }

    fun selectTab(id: Int) {
        if (tabs.tabs.none { it.id == id }) return
        applyTabs(tabs.select(id))
        startAddress = ""
        nav.toBrowser()
        tab.restore()
        trimLive()
    }

    fun closeTab(id: Int) {
        leaveRouter(runtimes[id] ?: return)
        applyTabs(tabs.close(id))
        if (nav.current != AppScreen.Tabs) tab.restore()
    }

    /** The tab goes back to the start page. */
    fun leaveRouter(which: BrowserTab = tab) {
        val left = which.target
        which.close()
        applyTabs(tabs.setTarget(which.id, null))
        if (left != null) wipeAfter(left, which)
    }

    private fun trimLive(maxLive: Int = TabsModel.maxLiveFor(lowRam)) {
        val live = runtimes.values.filter { it.webView != null }.map { it.id }.toSet()
        val busy = runtimes.values.filter { it.busy }.map { it.id }.toSet()
        tabs.toDiscard(live, maxLive, busy).forEach { runtime(it).discard() }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) {
            trimLive(maxLive = 1)
        }
    }

    // ------------------------------------------------------------------ discovery and status

    fun scan(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (scanning || (!force && scannedAt != 0L && now - scannedAt < SCAN_EVERY_MS)) return
        scannedAt = now
        scanJob?.cancel()
        found.clear()
        scanning = true
        scanJob = scope.launch {
            try {
                Prober(network, network)
                    .discover(Gateways(network.networks))
                    .flowOn(Dispatchers.IO)
                    .collect { event ->
                        when (event) {
                            is DiscoveryEvent.State -> networkState = event.networkState
                            is DiscoveryEvent.Found -> found.add(event.result)
                            is DiscoveryEvent.VpnLockdown -> message(R.string.app_vpn_blocks)
                        }
                    }
            } finally {
                scanning = false
            }
        }
    }

    /** IPv4 addresses found, gateways first, for the start page's chips. */
    fun foundHosts(): List<String> {
        val gateways = gatewayAddresses()
        return found.filter { it.address is Inet4Address }
            .sortedByDescending { it.hostAddress in gateways }
            .map { foundAddress(it) }
    }

    fun gatewayAddresses(): Set<String> =
        (networkState as? NetworkState.Ready)?.networks.orEmpty()
            .flatMap { it.gateways }
            .mapNotNull { it.hostAddress }
            .toSet()

    fun refreshStatuses(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - statusesAt < STATUS_EVERY_MS && routers.all { it.id in statuses }) return
        statusesAt = now
        val prober = Prober(network, network)
        val limit = Semaphore(3)
        for (router in routers) {
            if (router.id !in statuses) statuses[router.id] = RouterStatus.Checking
            scope.launch {
                limit.withPermit {
                    val answered = prober.checkConnection(router.address) is ConnectionCheckResult.Answered
                    statuses[router.id] = if (answered) RouterStatus.Online else RouterStatus.Offline
                }
            }
        }
    }

    private fun checkOne(router: SavedRouter) {
        statuses[router.id] = RouterStatus.Checking
        scope.launch {
            when (val result = Prober(network, network).checkConnection(router.address)) {
                is ConnectionCheckResult.Answered -> {
                    statuses[router.id] = RouterStatus.Online
                    toast(RouterToast.Answered(router.name, result.roundTripMillis), router.id)
                }

                is ConnectionCheckResult.NotAnswering -> {
                    statuses[router.id] = RouterStatus.Offline
                    message(text(R.string.app_no_answer, router.name), warn = true)
                }
            }
        }
    }

    // ------------------------------------------------------------------ my routers

    fun showRouters() {
        routerQuery = ""
        routerMenuId = null
        nav.push(AppScreen.Routers)
        refreshStatuses()
    }

    fun routerAction(id: String, action: RouterMenuAction) {
        routerMenuId = null
        val router = repository.get(id) ?: return
        when (action) {
            RouterMenuAction.Open -> openSaved(id)
            RouterMenuAction.OpenInNewTab -> openSaved(id, newTab = true)
            RouterMenuAction.CopyAddress -> {
                copy(Addresses.display(Addresses.savedUrl(router)))
                // Android 13+ shows its own confirmation
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) message(R.string.app_copied)
            }

            RouterMenuAction.CheckConnection -> checkOne(router)
            RouterMenuAction.ForgetSignIn -> forgetSignIn(id)
            RouterMenuAction.Edit -> editRouter(id)
            RouterMenuAction.Remove -> nav.overlay = AppOverlay.ConfirmRemove(id)
        }
    }

    private fun closeTabsOf(id: String) {
        runtimes.values.filter { it.target?.routerId == id }.toList().forEach { leaveRouter(it) }
    }

    fun forgetSignIn(id: String) {
        closeTabsOf(id)
        repository.forgetSignIn(id)
        routersChanged()
        message(R.string.app_signin_forgotten)
    }

    fun removeRouter(id: String) {
        nav.overlay = null
        closeTabsOf(id)
        repository.remove(id)
        prefs.setIcon(id, null)
        statuses.remove(id)
        routersChanged()
        if (nav.current is AppScreen.AddEdit) closeEditor()
    }

    // ------------------------------------------------------------------ add / edit

    fun addRouter(address: String = "") {
        editorRouterId = null
        editor = AddEditUiState(
            mode = AddEditMode.Add,
            address = address,
            // the silent sign-in needs the location permission, which the app does not ask for
            showSilentOption = false,
            initialFocus = AddEditField.Name,
        )
        nav.push(AppScreen.AddEdit(null, address))
    }

    fun editRouter(id: String, rememberOn: Boolean = false) {
        val router = repository.get(id) ?: return
        editorRouterId = id
        editor = AddEditUiState(
            mode = AddEditMode.Edit,
            name = router.name,
            address = router.address,
            icon = prefs.icon(id),
            remember = router.hasPassword || rememberOn,
            user = router.user,
            showSilentOption = false,
        )
        nav.push(AppScreen.AddEdit(id))
    }

    fun saveEditor() {
        val draft = editor ?: return
        val id = editorRouterId
        val old = id?.let(repository::get)
        val password = draft.password.toCharArray()
        try {
            if (draft.remember && old?.hasPassword != true && password.isEmpty()) {
                message(R.string.app_type_password, warn = true)
                return
            }
            val kept = password.takeIf { draft.remember }
            // editing an open router changes what may be sent: that open ends here
            val changed = old != null && (
                old.address != draft.address.trim() || old.user != draft.user ||
                    password.isNotEmpty() || draft.remember != old.hasPassword
                )
            if (id != null && changed) closeTabsOf(id)
            val result = if (id == null) {
                repository.add(draft.name, draft.address, draft.user, kept)
            } else {
                // validated first, so that a bad edit does not cost the saved sign-in
                val checked = repository.update(id, draft.name, draft.address, draft.user, kept)
                if (checked is SaveResult.Saved && !draft.remember) repository.forgetSignIn(id)
                checked
            }
            when (result) {
                is SaveResult.Saved -> {
                    prefs.setIcon(result.router.id, draft.icon)
                    statuses.remove(result.router.id)
                    routersChanged()
                    val open = openAfterSave
                    closeEditor()
                    if (open == result.router.id) openSaved(open) else refreshStatuses(force = true)
                }

                SaveResult.BadName -> message(R.string.app_bad_name, warn = true)
                SaveResult.BadAddress -> message(R.string.app_not_an_address, warn = true)
                SaveResult.NoSuchRouter -> message(R.string.app_router_gone, warn = true)
                SaveResult.NotStored -> message(R.string.app_not_stored, warn = true)
            }
        } finally {
            password.fill('\u0000')
            routersChanged()
        }
    }

    /** Also drops what was typed. */
    fun closeEditor() {
        editor = null
        editorRouterId = null
        openAfterSave = null
        if (nav.current is AppScreen.AddEdit) nav.pop()
    }

    fun removeFromEditor() {
        editorRouterId?.let { nav.overlay = AppOverlay.ConfirmRemove(it) }
    }

    // ------------------------------------------------------------------ onboarding

    fun splashFinished() {
        if (nav.current != AppScreen.Splash) return
        nav.replaceAll(if (prefs.onboardingDone) AppScreen.Browser else AppScreen.Onboarding)
    }

    fun showTour() {
        onboarding = OnboardingUiState(selectedRouterIp = "", discoveredRouters = emptyList())
        nav.push(AppScreen.Onboarding)
    }

    /** The state with what discovery has found so far. */
    fun onboardingUi(): OnboardingUiState {
        val options = discoveredOptions(found, gatewayAddresses(), text(R.string.app_router))
        val selected = onboarding.selectedRouterIp.ifEmpty { options.firstOrNull()?.ip.orEmpty() }
        return onboarding.copy(
            discoveredRouters = options,
            selectedRouterIp = selected,
            comparisonConnectedIp = selected.ifEmpty { Addresses.COMMON.first() },
        )
    }

    fun updateOnboarding(change: (OnboardingUiState) -> OnboardingUiState) {
        onboarding = change(onboarding)
    }

    fun onboardingNext() {
        val ui = onboardingUi()
        when (ui.step) {
            OnboardingStep.Welcome -> step(OnboardingStep.WhyBrowserSaysNo)
            OnboardingStep.WhyBrowserSaysNo -> step(OnboardingStep.LocalNetworkPermission)
            OnboardingStep.LocalNetworkPermission -> {
                step(OnboardingStep.FindRouter)
                scan(force = true)
            }

            OnboardingStep.FindRouter -> {
                val address = ui.manualIpInput.trim().ifEmpty { ui.selectedRouterIp }
                if (Addresses.toUrl(address) == null) {
                    message(R.string.app_pick_router, warn = true)
                    return
                }
                onboarding = onboarding.copy(step = OnboardingStep.SaveRouter, selectedRouterIp = address)
            }

            OnboardingStep.SaveRouter -> {
                val name = ui.routerNameInput.ifBlank { text(R.string.app_router) }
                when (val result = repository.add(name, ui.selectedRouterIp)) {
                    is SaveResult.Saved -> {
                        prefs.setIcon(result.router.id, ui.selectedIcon.image())
                        openAfterSave = result.router.id
                        routersChanged()
                        onboarding = onboarding.copy(step = OnboardingStep.Done, routerNameInput = name)
                    }

                    else -> message(R.string.app_not_stored, warn = true)
                }
            }

            OnboardingStep.Done -> finishOnboarding()
        }
    }

    fun onboardingBack() {
        val index = onboarding.step.index
        if (index > 0) step(OnboardingStep.entries[index - 1])
    }

    private fun step(next: OnboardingStep) {
        onboarding = onboarding.copy(step = next)
    }

    /** Skip, or "Open router" at the end. */
    fun finishOnboarding() {
        val saved = openAfterSave.takeIf { onboarding.step == OnboardingStep.Done }
        val withSignIn = onboarding.rememberSignIn
        prefs.onboardingDone = true
        openAfterSave = null
        nav.toBrowser()
        if (saved == null) return
        if (withSignIn) {
            // the user name and password are typed in the editor; it opens the router when saved
            editRouter(saved, rememberOn = true)
            openAfterSave = saved
        } else {
            openSaved(saved)
        }
    }

    // ------------------------------------------------------------------ menu, settings

    fun menu(action: BrowserMenuAction) {
        nav.overlay = null
        when (action) {
            BrowserMenuAction.NewTab -> newTab()
            BrowserMenuAction.MyRouters -> showRouters()
            BrowserMenuAction.AddRouter -> addRouter(tab.target?.takeIf { it.routerId == null }?.let { Addresses.display(it.url) }.orEmpty())
            BrowserMenuAction.FindOnPage -> {
                if (tab.webView == null || !tab.pageShown || tab.pageError != null) {
                    message(R.string.app_no_page)
                } else {
                    nav.toBrowser()
                    tab.findOpen()
                }
            }

            BrowserMenuAction.SecurityForOldRouters, BrowserMenuAction.SavedSignIns -> nav.push(AppScreen.Security)
            BrowserMenuAction.ClearBrowsingData -> clearBrowsingData()
            BrowserMenuAction.Settings -> nav.push(AppScreen.Settings)
            BrowserMenuAction.HelpAndFeedback -> message(R.string.app_not_available)
            BrowserMenuAction.AboutRouterPage -> nav.push(AppScreen.About)
        }
    }

    fun openSection(section: SettingsSection) {
        when (section) {
            SettingsSection.General -> message(R.string.app_not_available)
            SettingsSection.Appearance -> nav.push(AppScreen.Appearance)
            SettingsSection.Security, SettingsSection.SavedSignIns -> nav.push(AppScreen.Security)
            SettingsSection.MyRouters -> showRouters()
            SettingsSection.About -> nav.push(AppScreen.About)
        }
    }

    fun clearBrowsingData() {
        runtimes.values.filter { it.target != null }.toList().forEach { leaveRouter(it) }
        prefs.clearRecents()
        tlsCache.clear()
        nav.toBrowser()
        scope.launch {
            wipeLock.withLock { Wipes.everything(activity, null) }
            message(R.string.app_data_cleared)
        }
    }

    fun chooseHero(art: RouterArtId) {
        prefs.hero = art
    }

    // ------------------------------------------------------------------ outside the app

    fun copy(value: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Router Page", value))
    }

    /** Only public http(s) links, and only after the user confirmed. */
    fun openInBrowser(uri: Uri) {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        if (!host.startExternal(intent)) message(R.string.app_no_browser, warn = true)
    }

    fun openWifiSettings() {
        if (!host.startExternal(Intent(Settings.ACTION_WIFI_SETTINGS))) message(R.string.app_not_available)
    }

    fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", activity.packageName, null),
        )
        if (!host.startExternal(intent)) message(R.string.app_not_available)
    }

    fun updateWebView() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=com.google.android.webview"),
        )
        if (!host.startExternal(intent)) message(R.string.app_no_browser, warn = true)
    }

    val webViewVersion: String? by lazy { WebViewCompat.getCurrentWebViewPackage(activity)?.versionName }

    fun diagnostics(): DiagnosticsInfo {
        val state = networkState ?: Gateways(network.networks).inspect()
        val ready = state as? NetworkState.Ready
        return DiagnosticsInfo(
            https = tab.url.startsWith("https://", true),
            tls = tab.tls,
            signInOutcome = tab.signInOutcome,
            networkName = ready?.networks?.firstOrNull()?.name,
            gateway = ready?.networks?.firstOrNull()?.gateways?.firstOrNull()?.hostAddress,
            vpn = state.vpnPresent,
            webViewVersion = webViewVersion,
        )
    }

    fun copyDiagnostics() {
        copy(sanitizedDiagnostics(diagnostics(), BuildConfig.VERSION_NAME, Build.VERSION.RELEASE))
        message(R.string.app_diagnostics_copied)
    }

    // ------------------------------------------------------------------ downloads

    /** "Save" of the download dialog: pick a place, then fetch over the router path. */
    fun saveDownload(from: BrowserTab) {
        val request = from.download ?: return
        from.download = null
        val spec = SafSaveHelper.planSave(request.contentDisposition, request.url, request.mimeType)
        val started = host.pick(SafSaveHelper.createDocumentIntent(spec)) { code, data ->
            val uri = data?.data
            if (code == Activity.RESULT_OK && uri != null) download(request, uri, spec.mimeType)
        }
        if (!started) message(R.string.app_no_file_picker, warn = true)
    }

    private fun download(request: DownloadRequest, uri: Uri, mimeType: String) {
        val fetcher = downloader ?: RouterDownloader(app.transport.scope, network).also { downloader = it }
        val resolver = activity.applicationContext.contentResolver
        message(R.string.app_saving)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    SafSaveHelper.openOutputStream(resolver, uri).use { fetcher.download(request, it) }
                } catch (e: IOException) {
                    DownloadResult.StorageError(e.javaClass.simpleName)
                }
            }
            if (result is DownloadResult.Success) {
                showSaved(SavedFile(uri, mimeType))
            } else {
                // no half or empty file is left behind
                withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(resolver, uri) } }
                RpLog.event("download.failed") { result.javaClass.simpleName }
                message(
                    if (result is DownloadResult.SizeLimitExceeded) R.string.app_download_too_big
                    else R.string.app_download_failed,
                )
            }
        }
    }

    private fun showSaved(file: SavedFile) {
        savedFile = file
        savedFileJob?.cancel()
        savedFileJob = scope.launch {
            delay(LONG_TOAST_MS)
            savedFile = null
        }
    }

    fun openSavedFile() {
        val file = savedFile ?: return
        savedFile = null
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(file.uri, file.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (!host.startExternal(intent)) message(R.string.app_no_viewer, warn = true)
    }

    // ------------------------------------------------------------------ the back button

    fun backState(): BackState {
        val browser = nav.current == AppScreen.Browser
        val current = if (browser) tab else null
        val popup = current?.popups?.lastOrNull()
        return BackState(
            screen = nav.current,
            canPop = nav.stack.size > 1,
            overlay = nav.overlay,
            routerMenuOpen = nav.current == AppScreen.Routers && routerMenuId != null,
            onboardingCanGoBack = onboarding.step.index in 1..4,
            tabDialog = current?.externalLink != null || current?.download != null,
            signInQuestion = current?.question != null,
            httpAuth = current?.auth != null,
            popup = popup != null,
            popupCanGoBack = popup?.webView?.canGoBack() == true,
            findOpen = current?.findQuery != null,
            routerOpen = current?.target != null,
            webCanGoBack = current?.pageShown == true && current.pageError == null && current.webView?.canGoBack() == true,
        )
    }

    fun back() {
        when (backAction(backState())) {
            BackAction.CloseOverlay -> nav.overlay = null
            BackAction.CloseRouterMenu -> routerMenuId = null
            BackAction.DismissTabDialog -> {
                tab.externalLink = null
                tab.download = null
            }

            BackAction.DenySignIn -> tab.answer(ConfirmAnswer.DENY)
            BackAction.CancelHttpAuth -> tab.cancelAuth()
            BackAction.PopupBack -> tab.popups.lastOrNull()?.webView?.goBack()
            BackAction.ClosePopup -> tab.popups.lastOrNull()?.let { tab.closePopup(it.webView) }
            BackAction.CloseFind -> tab.findClose()
            BackAction.OnboardingBack -> onboardingBack()
            BackAction.PopScreen -> if (nav.current is AppScreen.AddEdit) closeEditor() else nav.pop()
            BackAction.WebBack -> tab.goBack()
            BackAction.LeaveRouter -> leaveRouter()
            BackAction.Exit -> host.leave()
        }
    }

    /** Where a router's address is, for "Edit router" of an address that is not saved. */
    fun editCurrentRouter() {
        val target = tab.target ?: return
        val id = target.routerId
        if (id != null) {
            editRouter(id)
            // saving it may close this tab's router: open it again
            openAfterSave = id
        } else {
            addRouter(Addresses.display(target.url))
        }
    }

    fun routerName(target: TabTarget?): String? = target?.routerId?.let { id -> routers.firstOrNull { it.id == id }?.name }

    private companion object {
        const val MAX_TOASTS = 3
        const val TOAST_MS = 3_500L
        const val LONG_TOAST_MS = 7_000L
        const val SCAN_EVERY_MS = 60_000L
        const val STATUS_EVERY_MS = 15_000L
    }
}
