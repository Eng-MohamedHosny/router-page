package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.components.motion.DialogPresence
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.Presence
import io.github.engmohamedhosny.routerpage.ui.components.motion.SheetHost
import io.github.engmohamedhosny.routerpage.ui.components.motion.dialogCard
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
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
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptSheet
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
            // not SystemBars: the top bar itself reaches behind the status bar, as on a router page
            Box(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                RouterErrorScreen(
                    state = ui.error,
                    tabCount = top.tabCount,
                    topBar = actions.view.topBar,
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
        // a cover arrives at once (nothing of the page may be seen) and only leaves softly
        Presence(ui.loading, enter = EnterTransition.None, exit = fadeOut(tween(Motion.DIALOG_IN))) {
            Cover {
                LoadingScreen(it, LoadingCallbacks(topBar = actions.view.topBar, onCancel = actions.onCancelLoading))
            }
        }
        Presence(
            value = ui.find,
            enter = slideInVertically(tween(Motion.SHEET_OUT, easing = Motion.Decelerate)) { -it },
            exit = slideOutVertically(tween(Motion.DIALOG_OUT, easing = Motion.Accelerate)) { -it },
        ) { find ->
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
        Presence(ui.auth, enter = fadeIn(tween(Motion.DIALOG_IN)), exit = fadeOut(tween(Motion.DIALOG_OUT))) { auth ->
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
        PromptLayer(top, ui.prompt, actions)
        PopupLayer(ui.popup, actions.onClosePopup, popupContent)
        DialogPresence(ui.confirm?.let { it to ui.confirmWarns }) { (confirm, warns) ->
            Dialog(onDismiss = { actions.onAnswer(ConfirmAnswer.DENY) }, cardModifier = dialogCard()) {
                ConfirmQuestion(confirm, warns, actions.onAnswer)
            }
        }
        DialogPresence(ui.externalLink) {
            Dialog(onDismiss = actions.onCancelExternal, cardModifier = dialogCard()) {
                ExternalLinkDialog(it, actions.onCancelExternal, actions.onOpenExternal)
            }
        }
        DialogPresence(ui.saveFile) {
            Dialog(onDismiss = actions.onCancelSave, cardModifier = dialogCard()) {
                SaveFileDialog(it, actions.onCancelSave, actions.onSave)
            }
        }
    }
}

/**
 * Board M7's "Sign in to …?": the top bar, the router dimmed and blurred, and the question as a
 * sheet. Dragging or tapping it away answers "Not now".
 */
@Composable
private fun PromptLayer(top: TopBarState, prompt: SignInPromptUiState?, actions: RouterPageActions) {
    Presence(prompt, enter = fadeIn(tween(Motion.DIALOG_IN)), exit = fadeOut(tween(Motion.SHEET_OUT))) { shown ->
        val callbacks = SignInPromptCallbacks(
            topBar = actions.view.topBar,
            onNotNow = { actions.onAnswer(ConfirmAnswer.DENY) },
            onSignIn = { actions.onAnswer(ConfirmAnswer.ALLOW) },
        )
        val leaving = transition.targetState != EnterExitState.Visible
        Cover {
            BoardBackground(modifier = Modifier.fillMaxSize(), blobs = screenBlobs(420.dp)) {
                Column(Modifier.fillMaxSize()) {
                    BrowserTopBar(top, callbacks.topBar)
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .blur(4.dp, BlurredEdgeTreatment.Rectangle),
                        ) {
                            DimmedRouter(shown.routerName, shown.image)
                        }
                        SheetHost(
                            value = shown.takeUnless { leaving },
                            onDismiss = callbacks.onNotNow,
                            appear = true,
                        ) { state, _ ->
                            SignInPromptSheet(state, callbacks)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The router's pop-up window: a sheet down from 20 dp under the status bar. The page inside needs
 * its own vertical drags, so only the header drags the sheet.
 */
@Composable
private fun PopupLayer(
    popup: RouterPopupSheetState?,
    onClose: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    SheetHost(
        value = popup,
        onDismiss = onClose,
        sheetModifier = Modifier
            .statusBarsPadding()
            .padding(top = 20.dp),
        dragAnywhere = false,
    ) { shown, handle ->
        Box(
            Modifier
                .weight(1f)
                .swallowTouches(),
        ) {
            RouterPopupSheet(shown, onClose, drag = handle, content = content)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(RouterPageTheme.palette.dialog)
                .windowInsetsBottomHeight(WindowInsets.ime.union(WindowInsets.navigationBars)),
        )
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
fun Dialog(onDismiss: () -> Unit, cardModifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Scrim(onDismiss, Modifier.fillMaxSize())
        Box(
            cardModifier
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
    /** the extra answer gets the filled button too */
    filledExtra: Boolean = !emphasiseCancel,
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
            AnswerButton(extraLabel, onExtra, filled = filledExtra, Modifier.fillMaxWidth())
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
