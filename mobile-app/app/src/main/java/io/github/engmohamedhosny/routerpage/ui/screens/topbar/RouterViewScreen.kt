package io.github.engmohamedhosny.routerpage.ui.screens.topbar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BarButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.components.cssShadow
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.Presence
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** The compact "Opened with legacy TLS …" note under the bar. */
@Immutable
data class LegacyStripState(
    val tlsVersion: String,
    /** Null when nothing was signed in automatically. */
    val signedInUser: String? = null,
)

@Immutable
data class RouterViewUiState(
    val topBar: TopBarState,
    val legacyStrip: LegacyStripState? = null,
    /** False while the page is scrolled down: the bar and the strip hide. */
    val barVisible: Boolean = true,
    val showScrollUpHint: Boolean = false,
    val showPinchHint: Boolean = false,
    /** "Reloaded", after coming back to a tab that was discarded to save memory. */
    val showReloadedHint: Boolean = false,
)

@Immutable
data class RouterViewCallbacks(
    val topBar: TopBarCallbacks = TopBarCallbacks(),
    val onCloseStrip: () -> Unit = {},
    val onDismissReloaded: () -> Unit = {},
)

/** Board M3 "router view": the top bar around the router's own page, which [page] draws. */
@Composable
fun RouterViewScreen(
    state: RouterViewUiState,
    callbacks: RouterViewCallbacks,
    modifier: Modifier = Modifier,
    page: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RouterPageTheme.palette.bg)
            .then(if (state.barVisible) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars)),
    ) {
        AnimatedVisibility(
            visible = state.barVisible,
            enter = expandVertically(expandFrom = Alignment.Bottom),
            exit = shrinkVertically(shrinkTowards = Alignment.Bottom),
        ) {
            // the legacy note closes smoothly
            Column(Modifier.animateContentSize()) {
                BrowserTopBar(state.topBar, callbacks.topBar)
                state.legacyStrip?.let { LegacyStrip(it, callbacks.onCloseStrip) }
            }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                content = page,
            )
            Hint(state.showPinchHint, Modifier.align(Alignment.BottomEnd)) {
                PinchHint(
                    Modifier
                        .navigationBarsPadding()
                        .padding(end = 12.dp, bottom = 16.dp),
                )
            }
            Hint(state.showScrollUpHint, Modifier.align(Alignment.BottomCenter)) {
                ScrollUpHint(
                    Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 20.dp),
                )
            }
            Hint(state.showReloadedHint, Modifier.align(Alignment.TopCenter)) {
                ReloadedHint(
                    callbacks.onDismissReloaded,
                    Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp),
                )
            }
        }
    }
}

/** The notes over the page fade in and out. */
@Composable
private fun Hint(visible: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Presence(
        value = Unit.takeIf { visible },
        enter = fadeIn(tween(Motion.DIALOG_IN)),
        exit = fadeOut(tween(Motion.DIALOG_OUT)),
        modifier = modifier,
    ) {
        content()
    }
}

@Composable
private fun LegacyStrip(strip: LegacyStripState, onClose: () -> Unit) {
    val p = RouterPageTheme.palette
    Column(
        Modifier
            .fillMaxWidth()
            .background(p.okBar),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SvgIcon(BoardGlyphs.Shield24, 14.dp, p.ok)
            Text(
                text = strip.signedInUser
                    ?.let { stringResource(R.string.sa_strip_signed_in, strip.tlsVersion, it) }
                    ?: stringResource(R.string.sa_strip, strip.tlsVersion),
                style = rpStyle(12f, SemiBold, p.fg),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            BarButton(stringResource(R.string.sa_hide_note), onClose, size = 32.dp) {
                SvgIcon(BoardGlyphs.Close13, 12.dp, p.muted)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.glassLine),
        )
    }
}

@Composable
private fun PinchHint(modifier: Modifier) {
    Row(
        modifier = modifier
            .heightIn(min = 30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Color(0xB80F1B2A))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SvgIcon(BoardGlyphs.ZoomIn, 13.dp, Color.White)
        Text(stringResource(R.string.sa_pinch), style = rpStyle(12f, SemiBold, Color.White))
    }
}

@Composable
private fun ScrollUpHint(modifier: Modifier) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .cssShadow(Color(0x2E0A1428), blur = 30.dp, offsetY = 12.dp, shape = shape)
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(p.dialog)
            .border(1.dp, p.glassLine, shape)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SvgIcon(BoardGlyphs.ArrowUp, 14.dp, p.accent)
        Text(stringResource(R.string.sa_scroll_hint), style = rpStyle(12.5f, SemiBold, p.fg), maxLines = 1)
    }
}

/** From board M4: the hint over a tab that had to be reloaded. */
@Composable
private fun ReloadedHint(onDismiss: () -> Unit, modifier: Modifier) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .cssShadow(Color(0x330A1428), blur = 40.dp, offsetY = 16.dp, shape = shape)
            .clip(shape)
            .background(p.dialog)
            .border(1.dp, p.glassLine, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(p.soft),
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon(BoardGlyphs.Reload, 15.dp, p.accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(R.string.sa_reloaded_title), style = rpStyle(13.5f, Bold, p.fg))
            Text(stringResource(R.string.sa_reloaded_text), style = rpStyle(12f, color = p.muted))
        }
        BarButton(stringResource(R.string.sa_dismiss), onDismiss, size = 36.dp) {
            SvgIcon(BoardGlyphs.Close13, 12.dp, p.muted)
        }
    }
}
