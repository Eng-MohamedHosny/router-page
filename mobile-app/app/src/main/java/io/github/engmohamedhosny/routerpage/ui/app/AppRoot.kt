package io.github.engmohamedhosny.routerpage.ui.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.BuildConfig
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardSheet
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.Scrim
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.chipFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditScreen
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.EmptyStateScreen
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.EmptyStateUiState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.EmptyStateVariant
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.FileSavedToast
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.ui.screens.loading.ToastStack
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingScreen
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RoutersCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RoutersScreen
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RoutersUiState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutLinkAction
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutScreenState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AppearanceSettingsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AppearanceSettingsState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SecuritySettingsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SecuritySettingsState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsOverviewState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.BrowserMenuSheet
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.BrowserMenuSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsSheet
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.splash.DefaultSplashConcept
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashConcept
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashScreen
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartScreen
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartUiState
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabCardUi
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabKind
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsUiState
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** The whole app: the current screen, the sheets over it and the toasts over everything. */
@Composable
fun AppRoot(controller: AppController, onDarkChanged: (Boolean) -> Unit = {}) {
    val prefs = controller.prefs
    RouterPageTheme(theme = prefs.theme.theme, mode = prefs.mode) {
        val dark = RouterPageTheme.isDark
        SideEffect { onDarkChanged(dark) }
        BackHandler(onBack = controller::back)
        Box(Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            CurrentScreen(controller)
            Overlay(controller)
            Toasts(controller, Modifier.align(Alignment.BottomCenter))
            controller.splashPreview?.let { concept ->
                SplashScreen(
                    modifier = Modifier.swallowTouches(),
                    concept = concept,
                    hero = prefs.heroImage,
                    onFinished = { controller.splashPreview = null },
                )
            }
        }
    }
}

@Composable
private fun CurrentScreen(controller: AppController) {
    val nav = controller.nav
    val prefs = controller.prefs
    val topBar = TopBarCallbacks(
        onBack = controller::back,
        onAddressClick = {},
        onTabs = controller::showTabs,
        onMenu = { nav.overlay = AppOverlay.Menu },
    )
    when (val screen = nav.current) {
        AppScreen.Splash -> SplashScreen(
            concept = if (BuildConfig.DEBUG) prefs.splash else DefaultSplashConcept,
            hero = prefs.heroImage,
            onFinished = controller::splashFinished,
        )

        AppScreen.Onboarding -> SystemBars {
            OnboardingScreen(
                state = controller.onboardingUi(),
                onSkip = controller::finishOnboarding,
                onBack = controller::onboardingBack,
                onNext = controller::onboardingNext,
                // no runtime permission while targetSdk <= 36 (plan §17)
                onAllowLocalNetwork = controller::onboardingNext,
                onSelectRouter = { ip ->
                    controller.updateOnboarding { it.copy(selectedRouterIp = ip, manualIpInput = "") }
                },
                onManualIpChange = { text -> controller.updateOnboarding { it.copy(manualIpInput = text) } },
                onRouterNameChange = { text -> controller.updateOnboarding { it.copy(routerNameInput = text) } },
                onSelectIcon = { art -> controller.updateOnboarding { it.copy(selectedIcon = art) } },
                onRememberSignInChange = { on -> controller.updateOnboarding { it.copy(rememberSignIn = on) } },
            )
        }

        AppScreen.Browser -> BrowserScreen(controller, topBar)

        AppScreen.Tabs -> TabsScreen(
            tabsState(controller),
            TabsCallbacks(
                onBack = controller::back,
                onNewTab = controller::newTab,
                onSelect = { id -> id.toIntOrNull()?.let(controller::selectTab) },
                onCloseTab = { id -> id.toIntOrNull()?.let(controller::closeTab) },
            ),
        )

        AppScreen.Routers -> {
            if (controller.routers.isEmpty()) {
                SystemBars {
                    EmptyStateScreen(
                        state = EmptyStateUiState(EmptyStateVariant.NoRoutersSaved),
                        onPrimaryClick = { controller.addRouter() },
                        onSecondaryClick = {
                            controller.scan(force = true)
                            nav.overlay = AppOverlay.Scan
                        },
                        onBack = controller::back,
                        onMenuClick = topBar.onMenu,
                    )
                }
            } else {
                LaunchedEffect(Unit) { controller.refreshStatuses() }
                RoutersScreen(
                    RoutersUiState(
                        tabCount = controller.tabs.tabs.size,
                        routers = routerCards(
                            controller.routers,
                            controller.routerQuery,
                            controller.statuses,
                            prefs::icon,
                        ),
                        savedCount = controller.routers.size,
                        query = controller.routerQuery,
                        menuRouterId = controller.routerMenuId,
                    ),
                    RoutersCallbacks(
                        topBar = topBar,
                        onQueryChange = { controller.routerQuery = it },
                        onAdd = { controller.addRouter() },
                        onOpen = { controller.openSaved(it) },
                        onOpenMenu = { controller.routerMenuId = it },
                        onDismissMenu = { controller.routerMenuId = null },
                        onMenuAction = controller::routerAction,
                    ),
                )
            }
        }

        is AppScreen.AddEdit -> {
            val editor = controller.editor
            if (editor == null) {
                LaunchedEffect(screen) { nav.pop() }
            } else {
                AddEditScreen(
                    editor,
                    AddEditCallbacks(
                        onClose = controller::closeEditor,
                        onSave = controller::saveEditor,
                        onNameChange = { controller.editor = controller.editor?.copy(name = it) },
                        onAddressChange = { controller.editor = controller.editor?.copy(address = it) },
                        onIconChange = { controller.editor = controller.editor?.copy(icon = it) },
                        onRememberChange = { controller.editor = controller.editor?.copy(remember = it) },
                        onUserChange = { controller.editor = controller.editor?.copy(user = it) },
                        onPasswordChange = { controller.editor = controller.editor?.copy(password = it) },
                        onPasswordVisibleChange = {
                            controller.editor = controller.editor?.copy(passwordVisible = it)
                        },
                        onRemove = controller::removeFromEditor,
                    ),
                )
            }
        }

        AppScreen.Settings -> SystemBars {
            SettingsScreen(
                state = SettingsOverviewState(
                    savedSignInsCount = controller.routers.count { it.hasPassword },
                    savedRoutersCount = controller.routers.size,
                ),
                onBack = controller::back,
                onSelectSection = controller::openSection,
            )
        }

        AppScreen.Appearance -> SystemBars {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    AppearanceSettingsScreen(
                        state = AppearanceSettingsState(mode = prefs.mode, theme = prefs.theme, selectedHero = prefs.hero),
                        onBack = controller::back,
                        onSelectMode = { prefs.mode = it },
                        onSelectTheme = { prefs.theme = it },
                        onSelectHero = controller::chooseHero,
                    )
                }
                if (BuildConfig.DEBUG) DebugSplashPicker(controller)
            }
        }

        AppScreen.Security -> {
            val alwaysOn = stringResource(R.string.app_always_on)
            // these protections cannot be turned off in this version
            val fixed: (Boolean) -> Unit = { controller.message(alwaysOn) }
            SystemBars {
                SecuritySettingsScreen(
                    state = SecuritySettingsState(
                        allowLegacyTls = true,
                        acceptOldCertificates = true,
                        askBeforeSavedSignIn = prefs.askBeforeSavedSignIn,
                        blockPublicAddresses = true,
                        savedSignIns = savedSignIns(controller.routers, prefs::icon),
                    ),
                    onBack = controller::back,
                    onAllowLegacyTlsChange = fixed,
                    onAcceptOldCertificatesChange = fixed,
                    onAskBeforeSavedSignInChange = { prefs.askBeforeSavedSignIn = it },
                    onBlockPublicAddressesChange = fixed,
                    onForgetSignIn = controller::forgetSignIn,
                )
            }
        }

        AppScreen.About -> SystemBars {
            val webView = controller.webViewVersion?.substringBefore('.') ?: "?"
            AboutScreen(
                state = AboutScreenState(
                    versionLine = "Android ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · WebView $webView",
                ),
                onBack = controller::back,
                onLinkClick = { action ->
                    if (action == AboutLinkAction.ShowWelcomeTour) {
                        controller.showTour()
                    } else {
                        controller.message(R.string.app_not_available)
                    }
                },
            )
        }
    }
}

/** Debug builds only: pick a splash and play it, then land on the start page. */
@Composable
private fun DebugSplashPicker(controller: AppController) {
    val p = RouterPageTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Splash (debug)", style = rpStyle(12.5f, Bold, p.muted), modifier = Modifier.weight(1f))
        listOf(SplashConcept.DF, SplashConcept.D, SplashConcept.F).forEach { concept ->
            val selected = controller.prefs.splash == concept
            Text(
                concept.name,
                style = rpStyle(13f, Bold, if (selected) p.accent else p.fg),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) p.soft else chipFill())
                    .clickable(role = Role.Button) {
                        controller.prefs.splash = concept
                        // it lands on the start page, so that the hand-off can be seen
                        if (controller.tab.target != null) controller.newTab() else controller.nav.toBrowser()
                        controller.splashPreview = concept
                    }
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/** The current tab: the start page, or its router. */
@Composable
private fun BrowserScreen(controller: AppController, topBar: TopBarCallbacks) {
    val tab = controller.tab
    if (tab.target != null) {
        RouterTabScreen(
            controller,
            tab,
            topBar.copy(onAddressClick = { controller.nav.overlay = AppOverlay.Diagnostics }),
        )
        return
    }
    LaunchedEffect(Unit) {
        controller.scan()
        controller.refreshStatuses()
    }
    val prefs = controller.prefs
    StartScreen(
        StartUiState(
            tabCount = controller.tabs.tabs.size,
            address = controller.startAddress,
            chips = Addresses.chips(prefs.recents, controller.foundHosts()),
            routers = startRouters(controller.routers, controller.statuses, prefs::icon),
            hero = prefs.heroImage,
        ),
        StartCallbacks(
            topBar = topBar,
            onAddressChange = { controller.startAddress = it },
            onOpen = { controller.openTyped(controller.startAddress) },
            onChip = controller::openTyped,
            onSeeAll = controller::showRouters,
            onRouter = { controller.openSaved(it) },
        ),
    )
}

private fun tabsState(controller: AppController): TabsUiState {
    val model = controller.tabs
    return TabsUiState(
        tabs = model.tabs.map { entry ->
            val tab = controller.runtime(entry.id)
            val target = tab.target
            val saved = controller.routerName(target)
            TabCardUi(
                id = entry.id.toString(),
                title = saved ?: tab.title.ifBlank { target?.let { Addresses.display(it.url) }.orEmpty() },
                address = target?.let { Addresses.display(tab.url.ifEmpty { it.url }) }.orEmpty(),
                kind = if (target == null) TabKind.Start else TabKind.Router(brand = saved.orEmpty()),
                online = tab.pageError == null,
                selected = entry.id == model.selectedId,
                loading = target != null && tab.progress in 1..99,
                paused = tab.discarded,
                thumbnail = tab.thumbnail,
            )
        },
        limit = model.limit,
    )
}

@Composable
private fun BoxScope.Overlay(controller: AppController) {
    val nav = controller.nav
    val overlay = nav.overlay ?: return
    val dismiss = { nav.overlay = null }
    when (overlay) {
        AppOverlay.Menu -> Sheet(dismiss) {
            BrowserMenuSheet(
                state = BrowserMenuSheetState(zoomPercent = controller.tab.zoom, selectedTheme = controller.prefs.theme),
                onAction = controller::menu,
                onZoomOut = { controller.tab.zoomStep(up = false) },
                onZoomIn = { controller.tab.zoomStep(up = true) },
                onSelectTheme = { controller.prefs.theme = it },
            )
        }

        AppOverlay.Diagnostics -> Sheet(dismiss) {
            val tab = controller.tab
            DiagnosticsSheet(
                state = DiagnosticsSheetState(
                    subtitle = listOf(Addresses.display(tab.url), tab.title)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    rows = diagnosticsRows(controller.diagnostics()),
                ),
                onCopyDiagnostics = controller::copyDiagnostics,
            )
        }

        AppOverlay.Scan -> {
            if (!controller.scanning && controller.found.isEmpty()) {
                SystemBars(Modifier.swallowTouches()) {
                    EmptyStateScreen(
                        state = EmptyStateUiState(EmptyStateVariant.ScanFoundNothing, wifiSsid = null),
                        onPrimaryClick = { controller.scan(force = true) },
                        onSecondaryClick = {
                            nav.overlay = null
                            controller.leaveRouter()
                            nav.toBrowser()
                        },
                        onBack = dismiss,
                        onMenuClick = { nav.overlay = AppOverlay.Menu },
                    )
                }
            } else {
                Sheet(dismiss) { ScanSheet(controller) }
            }
        }

        is AppOverlay.ConfirmRemove -> Dialog(onDismiss = dismiss) {
            val name = controller.routers.firstOrNull { it.id == overlay.routerId }?.name.orEmpty()
            QuestionCard(
                title = stringResource(R.string.app_remove_title, name),
                body = stringResource(R.string.app_remove_text),
                confirmLabel = stringResource(R.string.sa_menu_remove),
                cancelLabel = stringResource(R.string.sa_cancel),
                onConfirm = { controller.removeRouter(overlay.routerId) },
                onCancel = dismiss,
            )
        }
    }
}

/** A bottom sheet over a scrim; its fill continues under the navigation bar. */
@Composable
private fun BoxScope.Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Scrim(onDismiss, Modifier.fillMaxSize())
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .swallowTouches(),
    ) {
        Box(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            content()
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(RouterPageTheme.palette.dialog)
                .windowInsetsBottomHeight(WindowInsets.navigationBars),
        )
    }
}

/** What discovery finds, as it finds it. */
@Composable
private fun ScanSheet(controller: AppController) {
    val p = RouterPageTheme.palette
    val options = discoveredOptions(controller.found, controller.gatewayAddresses(), stringResource(R.string.app_router))
    BoardSheet(padding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp), gap = 10.dp) {
        Text(
            stringResource(if (controller.scanning) R.string.app_scanning else R.string.app_scan_found),
            style = rpStyle(18f, ExtraBold, p.fg, tracking = -0.01f),
            modifier = Modifier.padding(top = 10.dp),
        )
        options.forEach { option ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(chipFill())
                    .clickable(role = Role.Button) {
                        controller.nav.overlay = null
                        controller.openTyped(option.ip)
                    }
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 15.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(option.name, style = rpStyle(14f, Bold, p.fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${option.ip} · ${option.badge}", style = rpStyle(12.5f, color = p.muted, ltr = true))
            }
        }
        BoardButton(
            text = stringResource(R.string.app_scan_again),
            onClick = { controller.scan(force = true) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Toasts(controller: AppController, modifier: Modifier) {
    Column(modifier.fillMaxWidth()) {
        if (controller.savedFile != null) {
            Box(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                FileSavedToast(onOpenFile = controller::openSavedFile)
            }
        }
        if (controller.toasts.isNotEmpty()) {
            ToastStack(
                toasts = controller.toasts.map { it.toast },
                onEdit = {
                    val entry = controller.toasts.firstOrNull { it.toast == RouterToast.WrongPassword }
                    controller.toasts.remove(entry)
                    entry?.routerId?.let { controller.editRouter(it) }
                },
            )
        }
    }
}
