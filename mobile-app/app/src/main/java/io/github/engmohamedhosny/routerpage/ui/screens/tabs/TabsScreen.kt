package io.github.engmohamedhosny.routerpage.ui.screens.tabs

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BarButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardToast
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.Presence
import io.github.engmohamedhosny.routerpage.ui.components.motion.swipeToClose
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.BoardHeader
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.HeroRouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterPicture
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.TabCountBox
import io.github.engmohamedhosny.routerpage.ui.components.blurredDiskProfile
import io.github.engmohamedhosny.routerpage.ui.components.boardColors
import io.github.engmohamedhosny.routerpage.ui.components.cardShadowColor
import io.github.engmohamedhosny.routerpage.ui.components.cssShadow
import io.github.engmohamedhosny.routerpage.ui.components.drawBlurredDisk
import io.github.engmohamedhosny.routerpage.ui.components.glassFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** What a tab holds. */
sealed interface TabKind {
    /** A new tab: the start page. */
    data object Start : TabKind

    /**
     * A router page. [brand] and the two colours only dress the stand-in thumbnail shown until a
     * real one exists.
     */
    @Immutable
    data class Router(
        val brand: String = "",
        val brandTop: Color = Color(0xFF2A62A8),
        val brandBottom: Color = Color(0xFF1B4A86),
    ) : TabKind
}

@Immutable
data class TabCardUi(
    val id: String,
    /** The router's name; ignored for a start tab. */
    val title: String,
    /** The router's address; ignored for a start tab. */
    val address: String,
    val kind: TabKind,
    val online: Boolean = true,
    val selected: Boolean = false,
    val loading: Boolean = false,
    /** Discarded to save memory: it reloads when opened. */
    val paused: Boolean = false,
    /** A snapshot of the page; null draws the stand-in. */
    val thumbnail: ImageBitmap? = null,
)

@Immutable
data class TabsUiState(
    val tabs: List<TabCardUi>,
    /** 4 tabs, 2 on low-RAM phones. */
    val limit: Int,
    /** The title of the tab just closed, which "Undo" brings back; null: no snackbar. */
    val closed: String? = null,
) {
    val atLimit: Boolean get() = tabs.size >= limit
}

@Immutable
data class TabsCallbacks(
    val onBack: () -> Unit = {},
    val onNewTab: () -> Unit = {},
    val onSelect: (String) -> Unit = {},
    val onCloseTab: (String) -> Unit = {},
    val onUndo: () -> Unit = {},
    /** Where a card is, from the root: the page shrinks into the current one. */
    val onCardPlaced: (id: String, bounds: Rect) -> Unit = { _, _ -> },
)

/** Board M4: the tab switcher. */
@Composable
fun TabsScreen(
    state: TabsUiState,
    callbacks: TabsCallbacks,
    modifier: Modifier = Modifier,
) {
    BoardBackground(modifier = modifier.fillMaxSize(), blobs = screenBlobs(420.dp)) {
        UndoSnackbar(
            state.closed,
            callbacks.onUndo,
            Modifier
                .align(Alignment.BottomCenter)
                .zIndex(1f),
        )
        Column(Modifier.fillMaxSize()) {
            Header(state, callbacks)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (state.atLimit) 14.dp else 16.dp,
                    bottom = 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (state.atLimit) {
                    item(key = "limit", span = { GridItemSpan(maxLineSpan) }) {
                        // 16 dp above the first row, like the board (the grid adds 14)
                        LimitBanner(
                            state.limit,
                            Modifier
                                .animateItem()
                                .padding(bottom = 2.dp),
                        )
                    }
                }
                items(state.tabs, key = { it.id }) { tab ->
                    TabCard(
                        tab,
                        callbacks,
                        Modifier
                            // the other cards slide over to fill the gap
                            .animateItem(
                                fadeInSpec = tween(Motion.SHEET_IN, easing = Motion.Decelerate),
                                placementSpec = tween(Motion.SHEET_IN, easing = Motion.Emphasized),
                                fadeOutSpec = tween(Motion.DIALOG_OUT, easing = Motion.Accelerate),
                            )
                            .swipeToClose(tab.id) { callbacks.onCloseTab(tab.id) }
                            .onGloballyPositioned { callbacks.onCardPlaced(tab.id, it.boundsInRoot()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(state: TabsUiState, callbacks: TabsCallbacks) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    BoardHeader(startPadding = 4.dp, endPadding = 8.dp, spacing = 4.dp) {
        BarButton(stringResource(R.string.sa_back), callbacks.onBack) {
            SvgIcon(BoardGlyphs.Back, 20.dp, p.fg)
        }
        TabCountBox(state.tabs.size, Modifier.padding(start = 2.dp), size = 26.dp, fontSize = 12.5f)
        Text(
            stringResource(R.string.sa_tabs),
            style = rpStyle(18f, ExtraBold, p.fg, tracking = -0.01f),
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp),
        )
        val shape = RoundedCornerShape(14.dp)
        val label = stringResource(R.string.sa_new_tab)
        val full = state.atLimit
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(shape)
                .background(if (full) p.divider else board.addBg)
                .then(
                    if (!full && board.addLine.alpha > 0f) Modifier.border(1.dp, board.addLine, shape) else Modifier,
                )
                .clickable(enabled = !full, role = Role.Button, onClick = callbacks.onNewTab)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon(BoardGlyphs.Plus, 20.dp, if (full) p.muted else board.addFg)
        }
    }
}

@Composable
private fun LimitBanner(limit: Int, modifier: Modifier) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    val shape = RoundedCornerShape(16.dp)
    val title = stringResource(R.string.sa_tab_limit_title)
    val text = stringResource(R.string.sa_tab_limit_text, limit)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(board.warnBg)
            .border(1.dp, board.warnLine, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SvgIcon(BoardGlyphs.Info, 16.dp, p.warn, Modifier.padding(top = 1.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = Bold)) { append(title) }
                append(" ")
                append(text)
            },
            style = rpStyle(12.5f, color = p.fg, line = 1.45f),
        )
    }
}

/** "Closed …" with "Undo", slid up from the bottom for as long as the close can be undone. */
@Composable
private fun UndoSnackbar(closed: String?, onUndo: () -> Unit, modifier: Modifier) {
    Presence(
        value = closed,
        enter = slideInVertically(tween(Motion.SHEET_OUT, easing = Motion.Decelerate)) { it } +
            fadeIn(tween(Motion.SHEET_OUT)),
        exit = slideOutVertically(tween(Motion.DIALOG_OUT, easing = Motion.Accelerate)) { it } +
            fadeOut(tween(Motion.DIALOG_OUT)),
        modifier = modifier,
    ) { title ->
        BoardToast(
            text = stringResource(R.string.app_tab_closed, title),
            dot = RouterPageTheme.palette.accent,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            actionLabel = stringResource(R.string.app_undo),
            onAction = onUndo,
        )
    }
}

@Composable
private fun TabCard(tab: TabCardUi, callbacks: TabsCallbacks, modifier: Modifier) {
    val p = RouterPageTheme.palette
    val isStart = tab.kind is TabKind.Start
    val newTab = stringResource(R.string.sa_new_tab)
    val title = if (isStart) newTab else tab.title
    val shape = RoundedCornerShape(20.dp)
    val border = if (tab.selected) 2.dp else 1.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .cssShadow(cardShadowColor(), blur = 36.dp, offsetY = 16.dp, shape = shape)
            .clip(shape)
            .background(glassFill())
            .border(border, if (tab.selected) p.accent else p.glassLine, shape)
            .clickable(role = Role.Tab) { callbacks.onSelect(tab.id) }
            .semantics { selected = tab.selected }
            .padding(border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .padding(start = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (tab.loading) Spinner() else SvgIcon(BoardGlyphs.RouterSmall, 14.dp, p.accent)
            Text(
                title,
                style = rpStyle(13f, Bold, p.fg),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            BarButton(stringResource(R.string.sa_close_tab, title), { callbacks.onCloseTab(tab.id) }, size = 38.dp) {
                SvgIcon(BoardGlyphs.Close13, 13.dp, p.muted)
            }
        }
        Thumbnail(tab)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp)
                .padding(start = 11.dp, end = 11.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dot = when {
                isStart -> p.accent
                tab.paused || !tab.online -> p.off
                else -> p.ok
            }
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Text(
                if (isStart) newTab else tab.address,
                style = rpStyle(11.5f, SemiBold, p.muted, ltr = !isStart),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Spinner() {
    val angle by rememberInfiniteTransition(label = "tab").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "tabSpin",
    )
    SvgIcon(BoardGlyphs.Spinner26, 14.dp, RouterPageTheme.palette.accent, Modifier.rotate(angle))
}

@Composable
private fun Thumbnail(tab: TabCardUi) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
            .fillMaxWidth()
            .height(174.dp)
            .clip(shape),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(1.dp),
        ) {
            val image = tab.thumbnail
            val faded = Modifier
                .fillMaxSize()
                .alpha(if (tab.paused) 0.45f else 1f)
            when {
                image != null -> Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = faded,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                )
                tab.kind is TabKind.Router -> RouterStandIn(tab.kind, faded)
                else -> StartStandIn()
            }
        }
        if (tab.paused) {
            PausedPill(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 9.dp, vertical = 9.dp),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .border(1.dp, p.divider, shape),
        )
    }
}

@Composable
private fun PausedPill(modifier: Modifier) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(13.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 26.dp)
            .clip(shape)
            .background(p.dialog)
            .border(1.dp, p.glassLine, shape)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        SvgIcon(BoardGlyphs.Reload, 11.dp, p.muted)
        Text(
            stringResource(R.string.sa_reloads_on_open),
            style = rpStyle(11f, Bold, p.muted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The board's mock router page. Router pages are left-to-right, so this is too. */
@Composable
private fun RouterStandIn(kind: TabKind.Router, modifier: Modifier) {
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.background(Color(0xFFE6EBF2))) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .background(Brush.verticalGradient(listOf(kind.brandTop, kind.brandBottom)))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(kind.brand, style = rpStyle(8f, Bold, Color.White), maxLines = 1)
            }
            Row(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .width(34.dp)
                        .fillMaxHeight()
                        .background(Color(0xFFD3DCE8)),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Heading(0.6f)
                    repeat(4) { Line() }
                    Heading(0.4f, Modifier.padding(top = 6.dp))
                    repeat(2) { Line() }
                }
            }
        }
    }
}

@Composable
private fun Heading(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth(fraction)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFF2A62A8)),
    )
}

@Composable
private fun Line() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(7.dp)
            .background(Color.White),
    )
}

/** A miniature of the start page. */
@Composable
private fun StartStandIn() {
    val p = RouterPageTheme.palette
    val profile = remember { blurredDiskProfile(70f, 30f) }
    Box(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .drawBehind {
                // 140 dp circle at left -50, bottom -40, blur 30
                drawBlurredDisk(
                    center = Offset(20.dp.toPx(), size.height - 30.dp.toPx()),
                    radius = 70.dp.toPx(),
                    sigma = 30.dp.toPx(),
                    color = p.blobA,
                    profile = profile,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RouterPicture(HeroRouterImage, Modifier.size(92.dp, 60.dp))
            val shape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    // CSS content-box: 120 + 2x8 padding + 2x1 border
                    .width(138.dp)
                    .clip(shape)
                    .background(glassFill())
                    .border(1.dp, p.glassLine, shape)
                    .padding(9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(80.dp, 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(p.fg.copy(alpha = 0.8f)),
                )
                val field = RoundedCornerShape(5.dp)
                Box(
                    Modifier
                        .size(102.dp, 16.dp)
                        .clip(field)
                        .background(p.field)
                        .border(1.dp, p.glassLine, field),
                )
            }
        }
    }
}
