package io.github.engmohamedhosny.routerpage.ui.screens.loading

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.BoardSheet
import io.github.engmohamedhosny.routerpage.ui.components.BoardSwitch
import io.github.engmohamedhosny.routerpage.ui.components.BoardTextField
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.FieldLabel
import io.github.engmohamedhosny.routerpage.ui.components.RouterArt
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterPicture
import io.github.engmohamedhosny.routerpage.ui.components.routerImageForRes
import io.github.engmohamedhosny.routerpage.ui.components.Scrim
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.components.boardColors
import io.github.engmohamedhosny.routerpage.ui.components.chipFill
import io.github.engmohamedhosny.routerpage.ui.components.cssShadow
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** "Sign in to {name}?": asked every session before a password goes over plain HTTP. */
@Immutable
data class SignInPromptUiState(
    val routerName: String,
    val url: String,
    val user: String,
    @param:DrawableRes val image: Int,
)

@Immutable
data class SignInPromptCallbacks(
    val topBar: TopBarCallbacks = TopBarCallbacks(),
    val onNotNow: () -> Unit = {},
    val onSignIn: () -> Unit = {},
)

/** The router's own HTTP 401 question. */
@Immutable
data class HttpAuthUiState(
    val host: String,
    val user: String = "",
    val password: String = "",
    val remember: Boolean = false,
) {
    /** Never prints the password. */
    override fun toString(): String = "HttpAuthUiState(remember=$remember)"
}

@Immutable
data class HttpAuthCallbacks(
    val topBar: TopBarCallbacks = TopBarCallbacks(),
    val onUserChange: (String) -> Unit = {},
    val onPasswordChange: (String) -> Unit = {},
    val onRememberChange: (Boolean) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onSignIn: () -> Unit = {},
)

/** [image] with its lights lit and holding still, where it is one of the catalog's. */
@Composable
private fun RouterStill(@DrawableRes image: Int, modifier: Modifier, alpha: Float) {
    val art = routerImageForRes(image)
    if (art != null) {
        RouterArt(art, modifier, alpha = alpha, animate = false)
    } else {
        RouterPicture(image, modifier, alpha)
    }
}

/** The board's stand-in for the page behind a prompt: the router's picture and name. */
@Composable
fun DimmedRouter(name: String, @DrawableRes image: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        // behind a blurred scrim: still, so that the blur is not redone every frame
        RouterStill(image, Modifier.size(150.dp, 120.dp), alpha = 0.9f)
        Text(
            name,
            style = rpStyle(20f, ExtraBold, RouterPageTheme.palette.fg, align = TextAlign.Center),
        )
    }
}

/**
 * The top bar over [behind], dimmed and blurred, with [overlay] on top of the scrim. Shared by the
 * sheet and the dialog.
 */
@Composable
private fun PromptScaffold(
    topBar: TopBarState,
    topBarCallbacks: TopBarCallbacks,
    onDismiss: () -> Unit,
    modifier: Modifier,
    behind: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    BoardBackground(modifier = modifier.fillMaxSize(), blobs = screenBlobs(420.dp)) {
        Column(Modifier.fillMaxSize()) {
            BrowserTopBar(topBar, topBarCallbacks)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .blur(4.dp, BlurredEdgeTreatment.Rectangle),
                    content = behind,
                )
                Scrim(onDismiss, Modifier.fillMaxSize())
                overlay()
            }
        }
    }
}

@Composable
fun SignInPromptScreen(
    topBar: TopBarState,
    state: SignInPromptUiState,
    callbacks: SignInPromptCallbacks,
    modifier: Modifier = Modifier,
    behind: @Composable BoxScope.() -> Unit = { DimmedRouter(state.routerName, state.image) },
) {
    PromptScaffold(topBar, callbacks.topBar, callbacks.onNotNow, modifier, behind) {
        SignInPromptSheet(state, callbacks, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun SignInPromptSheet(
    state: SignInPromptUiState,
    callbacks: SignInPromptCallbacks,
    modifier: Modifier = Modifier,
) {
    val p = RouterPageTheme.palette
    val title = stringResource(R.string.sa_ask_title, state.routerName)
    BoardSheet(
        padding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 0.dp),
        gap = 14.dp,
        modifier = modifier.semantics { paneTitle = title },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.soft),
                contentAlignment = Alignment.Center,
            ) {
                SvgIcon(BoardGlyphs.MenuKey, 20.dp, p.accent)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = rpStyle(19f, ExtraBold, p.fg, tracking = -0.01f))
                Text(stringResource(R.string.sa_ask_text), style = rpStyle(13f, color = p.muted))
            }
        }
        val card = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(card)
                .background(chipFill())
                .border(1.dp, p.glassLine, card)
                .padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val art = routerImageForRes(state.image)
            if (art != null) RouterArt(art, Modifier.size(38.dp)) else RouterPicture(state.image, Modifier.size(38.dp))
            Column(Modifier.weight(1f)) {
                Text(state.routerName, style = rpStyle(14f, Bold, p.fg))
                Text("${state.url} · ${state.user}", style = rpStyle(12.5f, color = p.muted, ltr = true))
            }
            Text(
                stringResource(R.string.sa_badge_http),
                style = rpStyle(10.5f, Bold, p.warn, tracking = 0.05f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.warnSoft)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(stringResource(R.string.sa_ask_note), style = rpStyle(12.5f, color = p.muted, line = 1.5f))
        Row(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BoardButton(
                text = stringResource(R.string.sa_not_now),
                onClick = callbacks.onNotNow,
                modifier = Modifier.weight(1f),
                fill = chipFill(),
                ink = p.fg,
                line = p.glassLine,
                weight = SemiBold,
            )
            BoardButton(
                text = stringResource(R.string.sa_sign_in),
                onClick = callbacks.onSignIn,
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}

@Composable
fun HttpAuthScreen(
    topBar: TopBarState,
    state: HttpAuthUiState,
    callbacks: HttpAuthCallbacks,
    modifier: Modifier = Modifier,
    behind: @Composable BoxScope.() -> Unit = { DimmedRouter("", RouterImage.SetA6.res) },
) {
    PromptScaffold(topBar, callbacks.topBar, onDismiss = {}, modifier, behind) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                // board: top 190 of the screen, i.e. 133 below the 57 dp header
                .padding(start = 16.dp, end = 16.dp, top = 133.dp, bottom = 16.dp),
        ) {
            HttpAuthDialog(state, callbacks)
        }
    }
}

/** CSS `margin-top: -[by]`. */
private fun Modifier.pullUp(by: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val shift = by.roundToPx()
    layout(placeable.width, placeable.height - shift) { placeable.place(0, -shift) }
}

@Composable
fun HttpAuthDialog(
    state: HttpAuthUiState,
    callbacks: HttpAuthCallbacks,
    modifier: Modifier = Modifier,
) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    val shape = RoundedCornerShape(26.dp)
    val title = stringResource(R.string.sa_sign_in)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .cssShadow(Color(0x4D000000), blur = 90.dp, offsetY = 40.dp, shape = shape)
            .clip(shape)
            .background(p.dialog)
            .border(1.dp, p.glassLine, shape)
            // a tap inside the dialog must not reach the scrim
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .semantics { paneTitle = title }
            .padding(start = 19.dp, end = 19.dp, top = 21.dp, bottom = 17.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = rpStyle(21f, ExtraBold, p.fg, tracking = -0.02f))
        Text(
            stringResource(R.string.sa_auth_text, state.host),
            style = rpStyle(13f, color = p.muted, line = 1.5f),
            modifier = Modifier.pullUp(4.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.sa_username))
            BoardTextField(
                value = state.user,
                onValueChange = callbacks.onUserChange,
                placeholder = stringResource(R.string.sa_username),
                height = 48.dp,
                radius = 13.dp,
                ltr = true,
                requestFocus = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.sa_password))
            BoardTextField(
                value = state.password,
                onValueChange = callbacks.onPasswordChange,
                placeholder = stringResource(R.string.sa_password),
                height = 48.dp,
                radius = 13.dp,
                ltr = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { callbacks.onSignIn() }),
            )
        }
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val label = stringResource(R.string.sa_remember_router)
            BoardSwitch(state.remember, callbacks.onRememberChange, label, width = 44.dp, height = 26.dp, knob = 20.dp)
            Text(label, style = rpStyle(13.5f, SemiBold, p.fg))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            BoardButton(
                text = stringResource(R.string.sa_cancel),
                onClick = callbacks.onCancel,
                height = 46.dp,
                radius = 13.dp,
                fill = Color.Transparent,
                ink = p.fg,
                line = p.glassLine,
                fontSize = 14.5f,
                weight = SemiBold,
                padding = 19.dp,
            )
            BoardButton(
                text = stringResource(R.string.sa_sign_in),
                onClick = callbacks.onSignIn,
                height = 46.dp,
                radius = 13.dp,
                line = board.btnRing,
                fontSize = 14.5f,
                padding = 22.dp,
            )
        }
    }
}
