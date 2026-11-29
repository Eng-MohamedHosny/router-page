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
import io.github.engmohamedhosny.routerpage.discovery.Prober
import io.github.engmohamedhosny.routerpage.downloads.DownloadRequest
import io.github.engmohamedhosny.routerpage.downloads.DownloadResult
import io.github.engmohamedhosny.routerpage.downloads.FileUploadHelper
import io.github.engmohamedhosny.routerpage.downloads.RouterDownloader
import io.github.engmohamedhosny.routerpage.downloads.SafSaveHelper
import io.github.engmohamedhosny.routerpage.session.ExternalLinks
import io.github.engmohamedhosny.routerpage.session.RouterSessions
import io.github.engmohamedhosny.routerpage.session.SavedRouterEdits
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.signin.Origin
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
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutLinkAction
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AuthorLink
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsSection
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.BrowserMenuAction
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashConcept
import io.github.engmohamedhosny.routerpage.update.UpdateChecker
import io.github.engmohamedhosny.routerpage.update.UpdateController
import io.github.engmohamedhosny.routerpage.update.UpdateInfo
import io.github.engmohamedhosny.routerpage.update.UpdateResult
import java.io.IOException
import java.net.Inet4Address
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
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
    val activity: Activity,
    override val app: App,
    override val scope: CoroutineScope,
    private val host: AppHost,
    val prefs: AppPrefs = AppPrefs(activity),
) : TabEnvironment {

    private val repository = app.signInStorage.routers

    /** The LAN path of the proxy, shared by discovery, check connection and downloads. */
    private val transport = app.transport
    private val edits = SavedRouterEdits(repository, app.transport.httpAuth::disarm, ::closeTabsOf)

    override val sessions = RouterSessions(activity, app, scope)
    private val lowRam =
        (activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true

    val nav = Navigator()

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
        runtimes.keys.filter { id -> model.tabs.none { it.id == id } }.forEach { id ->
            runtimes.remove(id)?.let { sessions.forget(it.session) }
        }
    }

    // ------------------------------------------------------------------ screens' state

    var routers by mutableStateOf(repository.list())
        private set
    val statuses = mutableStateMapOf<String, RouterStatus>()
    var startAddress by mutableStateOf("")
    var routerQuery by mutableStateOf("")
    var routerMenuId by mutableStateOf<String?>(null)
    var editor by mutableStateOf<AddEditUiState?>(null)

    /** The address bar while it is typed in, or null. */
    var addressEdit by mutableStateOf<AddressEdit?>(null)
        private set

    /** The title of the closed tab that "Undo" would bring back, or null. */
    var closedTab by mutableStateOf<String?>(null)
        private set

    private val pendingClose = PendingClose<BrowserTab> { closed ->
        closed.leave()
        sessions.forget(closed.session)
    }
    private var undoJob: Job? = null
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

    init {
        applyTabs(tabs)
    }

    /** The update notifier: it only tells, it never downloads or installs. */
    val updates = UpdateController(
        prefs,
        scope,
        UpdateChecker(BuildConfig.UPDATE_REPO, BuildConfig.VERSION_CODE)::check,
    )

    /** Before anything loads: the startup wipe, and the proxy (plan §3.1, §5). Then the daily update check. */
    fun start() {
        sessions.start()
        updates.checkOnStart()
    }

    /** Out of sight: a closed tab does not stay open behind the user's back. */
    fun stopped() = commitClosedTab()

    fun destroy() {
        commitClosedTab()
        scanJob?.cancel()
        pendingFiles?.onReceiveValue(null)
        pendingFiles = null
        runtimes.values.forEach { it.close() }
        downloader?.close()
        editor = null
    }

    // ------------------------------------------------------------------ TabEnvironment

    override fun askBeforeSavedSignIn(): Boolean = prefs.askBeforeSavedSignIn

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
        commitClosedTab()
        nav.toBrowser()
        routerMenuId = null
        val current = tab
        applyTabs(tabs.setTarget(current.id, target))
        current.open(target)
        trimLive()
    }

    private fun openInNewTab(target: TabTarget) {
        commitClosedTab()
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
        commitClosedTab()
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
        cancelAddressEdit()
        keepThumbnail()
        nav.push(AppScreen.Tabs)
    }

    fun selectTab(id: Int) {
        if (tabs.tabs.none { it.id == id }) return
        commitClosedTab()
        applyTabs(tabs.select(id))
        startAddress = ""
        nav.toBrowser()
        tab.restore()
        trimLive()
    }

    /**
     * Takes the tab out. Its session ends (wipe and HTTP auth disarm, through the session core)
     * once it can no longer be undone.
     */
    fun closeTab(id: Int) {
        val closing = runtimes[id] ?: return
        commitClosedTab()
        val before = tabs
        val title = tabTitle(closing).ifEmpty { text(R.string.sa_new_tab) }
        closing.hold()
        // out of the map first, so that dropping it from the model does not forget its session
        runtimes.remove(id)
        pendingClose.hold(before, closing)
        applyTabs(tabs.close(id))
        closedTab = title
        undoJob = scope.launch {
            delay(UNDO_MS)
            commitClosedTab()
        }
        if (nav.current != AppScreen.Tabs) tab.restore()
    }

    fun undoCloseTab() {
        val (model, closed) = pendingClose.undo(tabs) ?: return
        undoJob?.cancel()
        closedTab = null
        runtimes[closed.id] = closed
        applyTabs(model)
    }

    /** The closed tab's time is up. */
    fun commitClosedTab() {
        undoJob?.cancel()
        closedTab = null
        pendingClose.commit()
    }

    /** What the tab switcher calls it; empty for a start tab. */
    fun tabTitle(which: BrowserTab): String {
        val target = which.target ?: return ""
        return routerName(target) ?: which.title.ifBlank { Addresses.display(target.url) }
    }

    // ------------------------------------------------------------------ the address bar

    /** The pill was tapped: it holds the address of what is shown, ready to be replaced. */
    fun beginAddressEdit() {
        val shown = tab.takeIf { nav.current == AppScreen.Browser }
        val url = shown?.target?.let { shown.url.ifEmpty { it.url } }
        shown?.findClose()
        addressEdit = AddressEdit(url?.let(Addresses::editText).orEmpty())
    }

    fun changeAddress(text: String) {
        addressEdit = addressEdit?.copy(text = text)
    }

    fun cancelAddressEdit() {
        addressEdit = null
    }

    fun submitAddress() {
        val edit = addressEdit ?: return
        when (val go = addressGo(edit)) {
            AddressGo.Close -> cancelAddressEdit()
            AddressGo.Reload -> {
                cancelAddressEdit()
                if (tab.pageError != null) tab.retry() else tab.reload()
            }

            AddressGo.Invalid -> message(R.string.app_not_an_address)
            is AddressGo.Open -> {
                cancelAddressEdit()
                openTyped(go.input)
            }
        }
    }

    /** The error page's "Open https": the same router and path on https, in this tab. */
    fun openHttps() {
        val target = tab.target ?: return
        val url = Addresses.httpsUrl(tab.url.ifEmpty { target.url }) ?: return
        openInCurrent(target.copy(url = url))
    }

    /** The tab goes back to the start page. */
    fun leaveRouter(which: BrowserTab = tab) {
        which.leave()
        applyTabs(tabs.setTarget(which.id, null))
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
            commitClosedTab()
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
                Prober(transport.dialer, transport.resolver)
                    .discover(Gateways(transport.networks))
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
        val prober = Prober(transport.dialer, transport.resolver)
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
            val prober = Prober(transport.dialer, transport.resolver)
            when (val result = prober.checkConnection(router.address)) {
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
        cancelAddressEdit()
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
        commitClosedTab()
        edits.forgetSignIn(id)
        routersChanged()
        message(R.string.app_signin_forgotten)
    }

    fun removeRouter(id: String) {
        nav.overlay = null
        commitClosedTab()
        edits.remove(id)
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

    fun editRouter(id: String) {
        val router = repository.get(id) ?: return
        editorRouterId = id
        editor = AddEditUiState(
            mode = AddEditMode.Edit,
            name = router.name,
            address = router.address,
            icon = prefs.icon(id),
            remember = router.hasPassword,
            user = router.user,
            showSilentOption = false,
        )
        nav.push(AppScreen.AddEdit(id))
    }

    fun saveEditor() {
        val draft = editor ?: return
        commitClosedTab()
        val outcome = edits.save(
            editorRouterId, draft.name, draft.address, draft.user, draft.remember,
            draft.password.toCharArray(),
        )
        routersChanged()
        when (outcome) {
            SavedRouterEdits.Outcome.PasswordMissing -> message(R.string.app_type_password, warn = true)
            is SavedRouterEdits.Outcome.Done -> onSaved(outcome.result, draft)
        }
    }

    private fun onSaved(result: SaveResult, draft: AddEditUiState) {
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

            OnboardingStep.SaveRouter -> saveFromOnboarding(ui)
            OnboardingStep.Done -> finishOnboarding()
        }
    }

    /** The Save step: stored exactly as Add router stores, the password in the Vault. */
    private fun saveFromOnboarding(ui: OnboardingUiState) {
        val name = ui.routerNameInput.ifBlank { text(R.string.app_router) }
        val outcome = edits.save(
            null, name, ui.selectedRouterIp, if (ui.rememberSignIn) ui.user else "", ui.rememberSignIn,
            ui.password.toCharArray(),
        )
        if (outcome !is SavedRouterEdits.Outcome.Done) {
            message(R.string.app_type_password, warn = true)
            return
        }
        when (val result = outcome.result) {
            is SaveResult.Saved -> {
                prefs.setIcon(result.router.id, ui.selectedIcon.image())
                openAfterSave = result.router.id
                routersChanged()
                // what was typed is not kept once it is stored
                onboarding = onboarding.copy(
                    step = OnboardingStep.Done,
                    routerNameInput = name,
                    password = "",
                    passwordVisible = false,
                )
            }

            SaveResult.BadAddress -> message(R.string.app_not_an_address, warn = true)
            else -> message(R.string.app_not_stored, warn = true)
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
        prefs.onboardingDone = true
        openAfterSave = null
        onboarding = onboarding.copy(password = "", passwordVisible = false)
        nav.toBrowser()
        if (saved != null) openSaved(saved)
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
            BrowserMenuAction.HelpAndFeedback -> nav.push(AppScreen.Help)
            BrowserMenuAction.AboutRouterPage -> nav.push(AppScreen.About)
        }
    }

    fun openSection(section: SettingsSection) {
        val screen = screenFor(section)
        if (screen == null) showRouters() else nav.push(screen)
    }

    fun aboutLink(action: AboutLinkAction) {
        if (action == AboutLinkAction.CheckForUpdates) {
            checkForUpdates()
            return
        }
        val screen = screenFor(action)
        if (screen == null) showTour() else nav.push(screen)
    }

    // ------------------------------------------------------------------ updates

    /** An update found shows itself ([updatePrompt]); anything else is said in a toast. */
    private fun checkForUpdates() = updates.checkNow { result ->
        when (result) {
            UpdateResult.UpToDate -> message(R.string.update_up_to_date)
            UpdateResult.Failed -> message(R.string.update_check_failed, warn = true)
            is UpdateResult.Available -> Unit
        }
    }

    /** The update to tell about now: it waits for anything else that is asking for the user. */
    fun updatePrompt(): UpdateInfo? {
        val offer = updates.offer ?: return null
        val screen = nav.current
        if (screen == AppScreen.Splash || screen == AppScreen.Onboarding || screen is AppScreen.AddEdit) return null
        if (nav.overlay != null || addressEdit != null) return null
        if (screen == AppScreen.Browser) {
            val current = tab
            if (current.question != null || current.auth != null) return null
            if (current.externalLink != null || current.download != null || current.popups.isNotEmpty()) return null
        }
        return offer
    }

    fun downloadUpdate(info: UpdateInfo) {
        updates.dismiss()
        openInBrowser(Uri.parse(info.apkUrl))
    }

    /** The offer stays, to be answered on coming back. */
    fun openReleaseNotes(info: UpdateInfo) = openInBrowser(Uri.parse(info.pageUrl))

    /** The tap on the button that names the page is the confirmation. */
    fun openAuthorLink(link: AuthorLink) = openInBrowser(Uri.parse(link.url))

    fun clearBrowsingData() {
        commitClosedTab()
        runtimes.values.filter { it.target != null }.toList().forEach { leaveRouter(it) }
        prefs.clearRecents()
        nav.toBrowser()
        scope.launch {
            sessions.wipeEverything()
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

    /** Only public http(s) links, and only after the user asked for it. */
    fun openInBrowser(uri: Uri) {
        if (!ExternalLinks.open(uri, host::startExternal)) message(R.string.app_no_browser, warn = true)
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
        val state = networkState ?: Gateways(transport.networks).inspect()
        val ready = state as? NetworkState.Ready
        val origin = Origin.of(tab.url.ifEmpty { tab.target?.url.orEmpty() })
        return DiagnosticsInfo(
            https = tab.url.startsWith("https://", true),
            tls = tab.tls,
            signInOutcome = tab.signInOutcome,
            networkName = ready?.networks?.firstOrNull()?.name,
            gateway = ready?.networks?.firstOrNull()?.gateways?.firstOrNull()?.hostAddress,
            vpn = state.vpnPresent,
            webViewVersion = webViewVersion,
            shortBody = origin?.let { transport.shortBody(it.host, it.port) },
            error = tab.pageError,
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
        val fetcher = downloader
            ?: RouterDownloader(transport.scope, transport.dialer, transport.ladder).also { downloader = it }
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
            addressEditing = addressEdit != null,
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
            BackAction.CancelAddressEdit -> cancelAddressEdit()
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
            BackAction.PopScreen -> when (nav.current) {
                is AppScreen.AddEdit -> closeEditor()
                AppScreen.Tabs -> {
                    nav.pop()
                    // a close may have shown a tab whose page was dropped
                    if (nav.current == AppScreen.Browser) tab.restore()
                }

                else -> nav.pop()
            }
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
        const val UNDO_MS = 3_000L
    }
}
