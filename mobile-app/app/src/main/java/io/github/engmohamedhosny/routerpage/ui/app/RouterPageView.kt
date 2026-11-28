package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.Scrim
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.chipFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.ExternalLinkDialog
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.ExternalLinkDialogState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.RouterPopupSheet
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.RouterPopupSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.SaveFileDialog
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.SaveFileDialogState
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorPrimaryAction
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorSecondaryAction
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorTipAction
import io.github.engmohamedhosny.routerpage.ui.screens.errors.RouterErrorPageState
import io.github.engmohamedhosny.routerpage.ui.screens.errors.RouterErrorScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.DimmedRouter
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.FindOnPageBar
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.FindOnPageBarState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewScreen
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewUiState
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.web.ConfirmText

/** Everything a router tab can show at once. Only [view] is always there. */
@Immutable
data class RouterPageUi(
    val view: RouterViewUiState,
    /** the router's picture, behind the sign-in prompts */
    val routerName: String,
    val image: Int,
    val loading: LoadingUiState? = null,
    val error: RouterErrorPageState? = null,
    /** "Sign in to …?" for the usual plain-http question */
    val prompt: SignInPromptUiState? = null,
    /** the other questions of the sign-in engine, which need their warning spelled out */
    val confirm: ConfirmText? = null,
    /** something changed since the password was saved: "Not now" is then the prominent answer */
    val confirmWarns: Boolean = false,
    val auth: HttpAuthUiState? = null,
    val find: FindOnPageBarState? = null,
    val popup: RouterPopupSheetState? = null,
    val externalLink: ExternalLinkDialogState? = null,
    val saveFile: SaveFileDialogState? = null,
)

data class RouterPageActions(
    val view: RouterViewCallbacks = RouterViewCallbacks(),
    val onCancelLoading: () -> Unit = {},
    val onErrorBack: () -> Unit = {},
    val onErrorPrimary: (ErrorPrimaryAction) -> Unit = {},
    val onErrorSecondary: (ErrorSecondaryAction) -> Unit = {},
    val onErrorTip: (ErrorTipAction) -> Unit = {},
    val onAnswer: (ConfirmAnswer) -> Unit = {},
    val onAuthChange: (HttpAuthUiState) -> Unit = {},
    val onAuthSubmit: () -> Unit = {},
    val onAuthCancel: () -> Unit = {},
    val onFind: (String) -> Unit = {},
    val onFindNext: (forward: Boolean) -> Unit = {},
    val onFindClose: () -> Unit = {},
    val onClosePopup: () -> Unit = {},
    val onCancelExternal: () -> Unit = {},
    val onOpenExternal: () -> Unit = {},
    val onCancelSave: () -> Unit = {},
    val onSave: () -> Unit = {},
)

/** A router tab: the page with everything the boards put over it, in the order they stack. */
@Composable
fun RouterPageView(
    ui: RouterPageUi,
    actions: RouterPageActions,
    page: @Composable BoxScope.() -> Unit,
    popupContent: @Composable BoxScope.() -> Unit = {},
) {
    val top = ui.view.topBar
    Box(Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
        if (ui.error != null) {
            SystemBars {
                RouterErrorScreen(
                    state = ui.error,
                    onBack = actions.onErrorBack,
                    onMenuClick = actions.view.topBar.onMenu,
                    onPrimaryAction = actions.onErrorPrimary,
                    onSecondaryAction = actions.onErrorSecondary,
                    onTipAction = actions.onErrorTip,
                )
            }
        } else {
            RouterViewScreen(ui.view, actions.view) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
                    content = page,
                )
            }
        }
        ui.loading?.let {
            Cover {
                LoadingScreen(it, LoadingCallbacks(topBar = actions.view.topBar, onCancel = actions.onCancelLoading))
            }
        }
        ui.find?.let { find ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(RouterPageTheme.palette.dialog)
                    .statusBarsPadding(),
            ) {
                FindOnPageBar(
                    state = find,
                    onQueryChange = actions.onFind,
                    onPreviousMatch = { actions.onFindNext(false) },
                    onNextMatch = { actions.onFindNext(true) },
                    onClose = actions.onFindClose,
                    autoFocus = true,
                )
            }
        }
        ui.auth?.let { auth ->
            Cover {
                HttpAuthScreen(
                    topBar = top,
                    state = auth,
                    callbacks = HttpAuthCallbacks(
                        topBar = actions.view.topBar,
                        onUserChange = { actions.onAuthChange(auth.copy(user = it)) },
                        onPasswordChange = { actions.onAuthChange(auth.copy(password = it)) },
                        onRememberChange = { actions.onAuthChange(auth.copy(remember = it)) },
                        onCancel = actions.onAuthCancel,
                        onSignIn = actions.onAuthSubmit,
                    ),
                    behind = { DimmedRouter(ui.routerName, ui.image) },
                )
            }
        }
        ui.prompt?.let { prompt ->
            Cover {
                SignInPromptScreen(
                    topBar = top,
                    state = prompt,
                    callbacks = SignInPromptCallbacks(
                        topBar = actions.view.topBar,
                        onNotNow = { actions.onAnswer(ConfirmAnswer.DENY) },
                        onSignIn = { actions.onAnswer(ConfirmAnswer.ALLOW) },
                    ),
                )
            }
        }
        ui.popup?.let { popup ->
            Box(Modifier.fillMaxSize()) {
                Scrim(actions.onClosePopup, Modifier.fillMaxSize())
                SystemBars(Modifier.padding(top = 20.dp)) {
                    RouterPopupSheet(popup, actions.onClosePopup, content = popupContent)
                }
            }
        }
        ui.confirm?.let { confirm ->
            Dialog(onDismiss = { actions.onAnswer(ConfirmAnswer.DENY) }) {
                ConfirmQuestion(confirm, ui.confirmWarns, actions.onAnswer)
            }
        }
        ui.externalLink?.let {
            Dialog(onDismiss = actions.onCancelExternal) {
                ExternalLinkDialog(it, actions.onCancelExternal, actions.onOpenExternal)
            }
        }
        ui.saveFile?.let {
            Dialog(onDismiss = actions.onCancelSave) {
                SaveFileDialog(it, actions.onCancelSave, actions.onSave)
            }
        }
    }
}

/** An opaque screen over the WebView: no touch may reach the page below. */
@Composable
private fun Cover(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .swallowTouches(),
        content = content,
    )
}

fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}

/** For the boards that do not apply the system insets themselves. */
@Composable
fun SystemBars(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(RouterPageTheme.palette.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            // the boards of part B have no keyboard padding of their own
            .imePadding()
            .then(modifier),
        content = content,
    )
}

/** A centred card over a scrim. */
@Composable
fun Dialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Scrim(onDismiss, Modifier.fillMaxSize())
        Box(
            Modifier
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 24.dp)
                .swallowTouches(),
        ) {
            content()
        }
    }
}

/** A question card with up to three answers. */
@Composable
fun QuestionCard(
    title: String,
    body: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    extraLabel: String? = null,
    onExtra: () -> Unit = {},
    /** the cancel answer gets the filled button */
    emphasiseCancel: Boolean = false,
) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.dialog.compositeOver(p.bg))
            .border(1.dp, p.glassLine, shape)
            .semantics { paneTitle = title }
            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = rpStyle(20f, ExtraBold, p.fg, tracking = -0.02f))
        Text(body, style = rpStyle(13.5f, color = p.muted, line = 1.5f))
        if (extraLabel != null) {
            AnswerButton(extraLabel, onExtra, filled = !emphasiseCancel, Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AnswerButton(cancelLabel, onCancel, filled = emphasiseCancel, Modifier.weight(1f))
            AnswerButton(confirmLabel, onConfirm, filled = !emphasiseCancel, Modifier.weight(1.4f))
        }
    }
}

@Composable
private fun AnswerButton(label: String, onClick: () -> Unit, filled: Boolean, modifier: Modifier) {
    val p = RouterPageTheme.palette
    if (filled) {
        BoardButton(text = label, onClick = onClick, modifier = modifier)
    } else {
        BoardButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            fill = chipFill(),
            ink = p.fg,
            line = p.glassLine,
            weight = SemiBold,
        )
    }
}

@Composable
private fun ConfirmQuestion(text: ConfirmText, warns: Boolean, onAnswer: (ConfirmAnswer) -> Unit) {
    QuestionCard(
        title = text.title,
        body = text.body,
        confirmLabel = stringResource(if (text.offerUpdate) R.string.app_sign_in_once else R.string.sa_sign_in),
        cancelLabel = stringResource(R.string.sa_not_now),
        onConfirm = { onAnswer(ConfirmAnswer.ALLOW) },
        onCancel = { onAnswer(ConfirmAnswer.DENY) },
        extraLabel = if (text.offerUpdate) stringResource(R.string.app_sign_in_trust) else null,
        onExtra = { onAnswer(ConfirmAnswer.ALLOW_AND_UPDATE) },
        emphasiseCancel = warns,
    )
}
