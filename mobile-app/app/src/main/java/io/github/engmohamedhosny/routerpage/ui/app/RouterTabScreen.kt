package io.github.engmohamedhosny.routerpage.ui.app

import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.engmohamedhosny.routerpage.downloads.SafSaveHelper
import io.github.engmohamedhosny.routerpage.signin.ConfirmReason
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.Router3DModel
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.ExternalLinkDialogState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.RouterPopupSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.SaveFileDialogState
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorPrimaryAction
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorSecondaryAction
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorTipAction
import io.github.engmohamedhosny.routerpage.ui.screens.errors.RouterErrorPageState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptUiState
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.FindOnPageBarState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.LegacyStripState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewUiState
import io.github.engmohamedhosny.routerpage.web.RouterError
import io.github.engmohamedhosny.routerpage.web.SignInText
import kotlinx.coroutines.delay

private const val MIN_WEBVIEW = 74
private const val HINT_MILLIS = 3_500L

/** A tab with a router, wired to the stateless screens. */
@Composable
fun RouterTabScreen(controller: AppController, tab: BrowserTab, topBar: TopBarCallbacks) {
    val target = tab.target ?: return
    val saved = target.routerId?.let { id -> controller.routers.firstOrNull { it.id == id } }
    val name = saved?.name ?: Addresses.display(target.url)
    val image = saved?.let { controller.prefs.icon(it.id) } ?: RouterImage.White2c

    var pinchHint by remember { mutableStateOf(false) }
    var scrollHint by remember { mutableStateOf(false) }
    val shown = tab.pageShown && tab.pageError == null
    LaunchedEffect(shown) {
        if (shown && controller.prefs.takeHint("pinch")) {
            pinchHint = true
            delay(HINT_MILLIS)
            pinchHint = false
        }
    }
    LaunchedEffect(tab.barVisible) {
        if (!tab.barVisible && controller.prefs.takeHint("scroll")) {
            scrollHint = true
            delay(HINT_MILLIS)
            scrollHint = false
        }
    }

    val ui = routerPageUi(controller, tab, target, name, image, pinchHint, scrollHint)
    val popup = tab.popups.lastOrNull()
    RouterPageView(
        ui = ui,
        actions = RouterPageActions(
            view = RouterViewCallbacks(
                topBar = topBar,
                onCloseStrip = { tab.stripClosed = true },
                onDismissReloaded = { tab.showReloaded = false },
            ),
            onCancelLoading = { controller.leaveRouter(tab) },
            onErrorPrimary = { action ->
                when (action) {
                    ErrorPrimaryAction.TryAgain -> tab.retry()
                    ErrorPrimaryAction.OpenSettings -> controller.openAppSettings()
                    ErrorPrimaryAction.UpdateWebView -> controller.updateWebView()
                    // confirmed first, like any public link
                    ErrorPrimaryAction.OpenInBrowser -> tab.externalLink = Uri.parse(tab.url)
                }
            },
            onErrorSecondary = { action ->
                when (action) {
                    ErrorSecondaryAction.EditRouter -> controller.editCurrentRouter()
                    ErrorSecondaryAction.NotNow -> controller.leaveRouter(tab)
                    ErrorSecondaryAction.OpenHttps -> controller.openHttps()
                    ErrorSecondaryAction.CopyReport -> controller.copyDiagnostics()
                }
            },
            onErrorTip = { action ->
                when (action) {
                    ErrorTipAction.ScanNetwork -> {
                        controller.scan(force = true)
                        controller.nav.overlay = AppOverlay.Scan
                    }

                    ErrorTipAction.OpenWifiSettings -> controller.openWifiSettings()
                    ErrorTipAction.AllowLocalNetwork -> controller.openAppSettings()
                }
            },
            onAnswer = tab::answer,
            onAuthChange = { tab.auth = it },
            onAuthSubmit = tab::submitAuth,
            onAuthCancel = tab::cancelAuth,
            onFind = tab::find,
            onFindNext = tab::findNext,
            onFindClose = tab::findClose,
            onClosePopup = { popup?.let { tab.closePopup(it.webView) } },
            onCancelExternal = { tab.externalLink = null },
            onOpenExternal = {
                val uri = tab.externalLink
                tab.externalLink = null
                uri?.let(controller::openInBrowser)
            },
            onCancelSave = { tab.download = null },
            onSave = { controller.saveDownload(tab) },
        ),
        page = { WebViewHost(tab.webView) },
        popupContent = { WebViewHost(popup?.webView) },
    )
}

@Composable
private fun routerPageUi(
    controller: AppController,
    tab: BrowserTab,
    target: TabTarget,
    name: String,
    image: RouterImage,
    pinchHint: Boolean,
    scrollHint: Boolean,
): RouterPageUi {
    val url = tab.url.ifEmpty { target.url }
    val address = Addresses.display(url)
    val version = shortTlsVersion(tab.tls?.version)
    val count = controller.tabs.tabs.size
    val https = url.startsWith("https://", true)
    val loading = !tab.pageShown && tab.pageError == null && !tab.discarded
    val bar = TopBarState(
        pill = AddressPillContent.Page(securityFor(url, version), address),
        tabCount = count,
        loadingProgress = tab.progress.takeIf { it in 1..99 }?.let { it / 100f },
    )
    val error = tab.pageError?.let { error ->
        errorPage(controller, error, url, name, image, tab.errorAfterSeconds)
    }
    val question = tab.question?.request
    val prompt = question?.takeIf { it.reason == ConfirmReason.ASK && it.unencrypted }?.let {
        SignInPromptUiState(routerName = it.name, url = it.host, user = it.user, image = image.res)
    }
    return RouterPageUi(
        view = RouterViewUiState(
            topBar = bar,
            legacyStrip = if (https && isLegacyTls(version) && !tab.stripClosed && version != null) {
                LegacyStripState(version, tab.signedInUser?.ifEmpty { null })
            } else {
                null
            },
            barVisible = tab.barVisible || tab.findQuery != null,
            showScrollUpHint = scrollHint && !tab.barVisible,
            showPinchHint = pinchHint,
            showReloadedHint = tab.showReloaded,
        ),
        routerName = name,
        image = image.res,
        loading = if (loading) {
            LoadingUiState(
                topBar = bar,
                routerName = name,
                address = address,
                steps = loadingSteps(tab.facts.copy(address = Addresses.display(target.url))),
                image = image.res,
                model = controller.prefs.hero.model ?: Router3DModel.Rezus,
            )
        } else {
            null
        },
        error = error,
        prompt = prompt,
        confirm = question?.takeIf { prompt == null }?.let(SignInText::confirm),
        confirmWarns = question != null && question.reason != ConfirmReason.ASK,
        auth = tab.auth,
        find = tab.findQuery?.let { FindOnPageBarState(it, tab.findActive, tab.findTotal) },
        popup = tab.popups.lastOrNull()?.let {
            RouterPopupSheetState(routerName = name, popupUrl = it.url.substringAfter("://"))
        },
        externalLink = tab.externalLink?.let { ExternalLinkDialogState(url = it.toString(), routerName = name) },
        saveFile = tab.download?.let {
            SaveFileDialogState(
                routerName = name,
                fileName = SafSaveHelper.planSave(it.contentDisposition, it.url, it.mimeType).filename,
                fileMeta = fileSize(it.contentLength),
            )
        },
    )
}

private fun errorPage(
    controller: AppController,
    error: RouterError,
    url: String,
    name: String,
    image: RouterImage,
    waitedSeconds: Int,
): RouterErrorPageState {
    val major = controller.webViewVersion?.substringBefore('.')?.toIntOrNull() ?: 0
    val state = RouterErrorPageState.fromProxyError(
        errorCode = error.code,
        address = Addresses.display(url),
        scheme = Origin.of(url)?.scheme,
        routerName = name,
        routerArt = image.art(),
        wifiSubnet = null,
        waitedSeconds = waitedSeconds.coerceAtLeast(1),
        currentWebViewVersion = major,
        minWebViewVersion = MIN_WEBVIEW,
    )
    // codes the boards have no page for keep the engine's one-line explanation
    if (state.fallbackExplanation == null) return state
    val explanation = if (error.code == BrowserTab.RENDER_GONE) {
        "The page crashed, and reloading it did not help."
    } else {
        error.explanation.ifBlank { state.fallbackExplanation }
    }
    return state.copy(fallbackExplanation = explanation)
}

/** Shows [view] (or nothing), moving it here from wherever it was. */
@Composable
fun WebViewHost(view: WebView?) {
    AndroidView(
        factory = { FrameLayout(it) },
        modifier = Modifier.fillMaxSize(),
        update = { container ->
            if (view == null) {
                container.removeAllViews()
            } else if (view.parent !== container) {
                (view.parent as? ViewGroup)?.removeView(view)
                container.removeAllViews()
                container.addView(view)
            }
        },
        onRelease = { it.removeAllViews() },
    )
}
