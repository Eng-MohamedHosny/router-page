package io.github.engmohamedhosny.routerpage.ui.screens.routers

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.BarButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.BoardSheet
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.Medium
import io.github.engmohamedhosny.routerpage.ui.components.RouterArt
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterPicture
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.SheetHost
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgGlyph
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.components.boardColors
import io.github.engmohamedhosny.routerpage.ui.components.cardShadowColor
import io.github.engmohamedhosny.routerpage.ui.components.cssShadow
import io.github.engmohamedhosny.routerpage.ui.components.glassFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
import io.github.engmohamedhosny.routerpage.ui.components.tightLines
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

@Immutable
data class RouterCardUi(
    val id: String,
    val name: String,
    val ip: String,
    val image: RouterImage,
    val status: RouterStatus,
    /** The saved sign-in's user name, or null. */
    val signInUser: String? = null,
    /** Shown after the address in the router menu, e.g. "HG531". */
    val model: String? = null,
)

@Immutable
data class RoutersUiState(
    val tabCount: Int,
    /** The routers that match [query]. */
    val routers: List<RouterCardUi>,
    val savedCount: Int,
    val query: String = "",
    /** The router whose menu sheet is open, or null. */
    val menuRouterId: String? = null,
)

enum class RouterMenuAction { Open, OpenInNewTab, CopyAddress, CheckConnection, ForgetSignIn, Edit, Remove }

@Immutable
data class RoutersCallbacks(
    val topBar: TopBarCallbacks = TopBarCallbacks(),
    val onQueryChange: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    /** The ⋯ button or a long press. */
    val onOpenMenu: (String) -> Unit = {},
    val onDismissMenu: () -> Unit = {},
    val onMenuAction: (String, RouterMenuAction) -> Unit = { _, _ -> },
)

/** Board M5: My routers, with search and the router menu as a bottom sheet. */
@Composable
fun RoutersScreen(
    state: RoutersUiState,
    callbacks: RoutersCallbacks,
    modifier: Modifier = Modifier,
) {
    val menuRouter = state.routers.firstOrNull { it.id == state.menuRouterId }
    val blur by animateDpAsState(
        if (menuRouter != null) 4.dp else 0.dp,
        tween(Motion.SHEET_OUT),
        label = "menuBlur",
    )
    Box(modifier.fillMaxSize()) {
        BoardBackground(
            // `backdrop-filter: blur(3px)` of the scrim: blur the page itself (API 31+)
            modifier = Modifier
                .fillMaxSize()
                .then(if (blur > 0.dp) Modifier.blur(blur, BlurredEdgeTreatment.Rectangle) else Modifier),
            blobs = screenBlobs(420.dp),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding(),
            ) {
                BrowserTopBar(
                    TopBarState(AddressPillContent.Internal(ROUTERS_URL), state.tabCount),
                    callbacks.topBar,
                )
                TitleRow(state.savedCount, callbacks.onAdd)
                SearchField(state.query, callbacks.onQueryChange)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.routers, key = { it.id }) { router ->
                        Box(Modifier.animateItem(), propagateMinConstraints = true) {
                            Tile(router, menuOpen = router.id == state.menuRouterId, callbacks = callbacks)
                        }
                    }
                }
            }
        }
        SheetHost(value = menuRouter, onDismiss = callbacks.onDismissMenu) { router, _ ->
            RouterMenuSheet(router, callbacks, Modifier)
        }
    }
}

private const val ROUTERS_URL = "routerpage://routers"

@Composable
private fun TitleRow(savedCount: Int, onAdd: () -> Unit) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 18.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.sa_my_routers),
                style = rpStyle(26f, ExtraBold, p.fg, tracking = -0.03f, line = 1.1f),
                modifier = Modifier.tightLines(26f, 1.1f),
            )
            Text(
                pluralStringResource(R.plurals.sa_saved_count, savedCount, savedCount),
                style = rpStyle(13f, color = p.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        BoardButton(
            text = stringResource(R.string.sa_add),
            onClick = onAdd,
            height = 44.dp,
            radius = 13.dp,
            fill = board.addBg,
            ink = board.addFg,
            line = board.addLine,
            fontSize = 14f,
            padding = if (board.addLine.alpha > 0f) 15.dp else 14.dp,
            leading = { SvgIcon(BoardGlyphs.Plus, 15.dp, board.addFg) },
        )
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val p = RouterPageTheme.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val active = focused || query.isNotEmpty()
    val shape = RoundedCornerShape(25.dp)
    val label = stringResource(R.string.sa_search)
    val style = rpStyle(15f, Medium, p.fg, align = TextAlign.Start)
    BasicTextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .fillMaxWidth()
            .semantics { contentDescription = label },
        textStyle = style,
        singleLine = true,
        interactionSource = interaction,
        cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clip(shape)
                    .background(glassFill())
                    .border(if (active) 2.dp else 1.dp, if (active) p.accent else p.glassLine, shape)
                    .padding(horizontal = if (active) 20.dp else 19.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SvgIcon(BoardGlyphs.Search, 18.dp, p.accent)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(label, style = style.copy(color = p.fg.copy(alpha = 0.6f)))
                    inner()
                }
            }
        },
    )
}

@Composable
private fun Tile(router: RouterCardUi, menuOpen: Boolean, callbacks: RoutersCallbacks) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(20.dp)
    val border = if (menuOpen) 2.dp else 1.dp
    val offline = router.status == RouterStatus.Offline
    val statusColor = when (router.status) {
        RouterStatus.Online -> p.ok
        RouterStatus.Offline -> p.off
        RouterStatus.Checking -> p.muted
    }
    val statusText = stringResource(
        when (router.status) {
            RouterStatus.Online -> R.string.sa_online
            RouterStatus.Offline -> R.string.sa_offline
            RouterStatus.Checking -> R.string.sa_checking
        },
    )
    val openLabel = stringResource(R.string.sa_open_router, router.name)
    val moreLabel = stringResource(R.string.sa_more_for, router.name)

    // the card whose menu is open lights up while the sheet comes
    val line by animateColorAsState(if (menuOpen) p.accent else p.glassLine, tween(Motion.MENU), label = "line")
    val more by animateColorAsState(
        if (menuOpen) p.soft else p.soft.copy(alpha = 0f),
        tween(Motion.MENU),
        label = "more",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .cssShadow(cardShadowColor(), blur = 36.dp, offsetY = 16.dp, shape = shape)
            .clip(shape)
            .background(glassFill())
            .border(border, line, shape),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = openLabel,
                    onLongClickLabel = moreLabel,
                    onLongClick = { callbacks.onOpenMenu(router.id) },
                    onClick = { callbacks.onOpen(router.id) },
                )
                .padding(border)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(statusText, style = rpStyle(11f, Bold, statusColor), maxLines = 1)
            }
            Box(
                modifier = Modifier
                    .padding(top = 4.dp, bottom = 6.dp)
                    .fillMaxWidth()
                    .height(84.dp)
                    .floorShadow(p.floor),
                contentAlignment = Alignment.Center,
            ) {
                val art = Modifier
                    .fillMaxWidth(0.8f)
                    .height(76.dp)
                // an offline router is the dimmed picture alone: no lights
                if (offline) {
                    RouterPicture(router.image.res, art, alpha = 0.5f)
                } else {
                    RouterArt(router.image, art)
                }
            }
            Text(router.name, style = rpStyle(14.5f, Bold, p.fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                router.ip,
                style = rpStyle(12.5f, color = p.muted, ltr = true),
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(p.divider),
            )
            val user = router.signInUser
            val credColor = if (user != null) p.accent else p.off
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                SvgIcon(if (user != null) BoardGlyphs.SavedSignIn else BoardGlyphs.AsksSignIn, 12.dp, credColor)
                Text(
                    if (user != null) {
                        stringResource(R.string.sa_signs_in_as, user)
                    } else {
                        stringResource(R.string.sa_asks_sign_in)
                    },
                    style = rpStyle(11f, SemiBold, credColor),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        BarButton(
            label = moreLabel,
            onClick = { callbacks.onOpenMenu(router.id) },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = border + 2.dp, end = border + 2.dp),
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(more),
                contentAlignment = Alignment.Center,
            ) {
                SvgIcon(BoardGlyphs.MoreHorizontal, 16.dp, p.muted)
            }
        }
    }
}

/** `radial-gradient(42% 10% at 50% 90%, floor, transparent)`. */
private fun Modifier.floorShadow(color: Color): Modifier = drawBehind {
    val rx = size.width * 0.42f
    val ry = size.height * 0.10f
    val center = Offset(size.width / 2f, size.height * 0.9f)
    scale(1f, ry / rx, pivot = center) {
        drawCircle(
            Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = center, radius = rx),
            radius = rx,
            center = center,
        )
    }
}

@Composable
private fun RouterMenuSheet(router: RouterCardUi, callbacks: RoutersCallbacks, modifier: Modifier) {
    val p = RouterPageTheme.palette
    BoardSheet(
        padding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 0.dp),
        handleBottom = 8.dp,
        modifier = modifier.semantics { paneTitle = router.name },
    ) {
        Column(
            Modifier
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RouterArt(router.image, Modifier.size(40.dp))
                Column {
                    Text(router.name, style = rpStyle(15f, ExtraBold, p.fg), maxLines = 1)
                    Text(
                        listOfNotNull(router.ip, router.model).joinToString(" · "),
                        style = rpStyle(12.5f, color = p.muted, ltr = true),
                        maxLines = 1,
                    )
                }
            }
            Box(
                Modifier
                    .padding(bottom = 4.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(p.divider),
            )
            fun act(action: RouterMenuAction): () -> Unit = { callbacks.onMenuAction(router.id, action) }
            MenuItem(BoardGlyphs.MenuOpen, R.string.sa_menu_open, act(RouterMenuAction.Open))
            MenuItem(BoardGlyphs.MenuNewTab, R.string.sa_menu_new_tab, act(RouterMenuAction.OpenInNewTab))
            Separator()
            MenuItem(BoardGlyphs.MenuCopy, R.string.sa_menu_copy, act(RouterMenuAction.CopyAddress))
            MenuItem(BoardGlyphs.MenuCheck, R.string.sa_menu_check, act(RouterMenuAction.CheckConnection))
            if (router.signInUser != null) {
                MenuItem(BoardGlyphs.MenuKey, R.string.sa_menu_forget, act(RouterMenuAction.ForgetSignIn))
            }
            MenuItem(BoardGlyphs.MenuEdit, R.string.sa_menu_edit, act(RouterMenuAction.Edit))
            Separator()
            MenuItem(BoardGlyphs.MenuRemove, R.string.sa_menu_remove, act(RouterMenuAction.Remove), p.bad)
        }
    }
}

@Composable
private fun MenuItem(
    glyph: SvgGlyph,
    label: Int,
    onClick: () -> Unit,
    color: Color = RouterPageTheme.palette.fg,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SvgIcon(glyph, 18.dp, color.copy(alpha = color.alpha * 0.85f))
        Text(stringResource(label), style = rpStyle(14.5f, Medium, color), maxLines = 1)
    }
}

@Composable
private fun Separator() {
    Box(
        Modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(RouterPageTheme.palette.divider),
    )
}
