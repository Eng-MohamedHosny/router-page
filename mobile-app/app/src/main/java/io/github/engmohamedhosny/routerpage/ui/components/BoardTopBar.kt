package io.github.engmohamedhosny.routerpage.ui.components

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** What the badge in the address pill says about the page. */
sealed interface PageSecurity {
    /** The app's own pages. */
    data object Local : PageSecurity

    /** A router reached over old TLS, e.g. version "1.0". */
    data class Tls(val version: String) : PageSecurity

    /** A router that only speaks plain HTTP. */
    data object Http : PageSecurity

    /** The page failed: the error badge, and a red line under the bar. */
    data object Error : PageSecurity
}

sealed interface AddressPillContent {
    /** The start page: LOCAL badge and the "Router IP or address" hint. */
    data object Start : AddressPillContent

    /** A router page. */
    data class Page(val security: PageSecurity, val address: String) : AddressPillContent

    /** An internal list page, e.g. `routerpage://routers`. */
    data class Internal(val url: String) : AddressPillContent
}

@Immutable
data class TopBarState(
    val pill: AddressPillContent,
    val tabCount: Int,
    val showBack: Boolean = true,
    /** 0..1 for the loading line on the bar's bottom edge, null when nothing is loading. */
    val loadingProgress: Float? = null,
    /** Not null: the pill is an editable field holding this text. */
    val addressEdit: String? = null,
)

@Immutable
data class TopBarCallbacks(
    val onBack: () -> Unit = {},
    val onAddressClick: () -> Unit = {},
    val onTabs: () -> Unit = {},
    val onMenu: () -> Unit = {},
    val onAddressChange: (String) -> Unit = {},
    /** "Go" on the keyboard. */
    val onAddressGo: () -> Unit = {},
    /** Escape, or the keyboard was put away. */
    val onAddressCancel: () -> Unit = {},
    /** A tap on the security badge of a router page; null: the badge is part of the pill. */
    val onSecurityClick: (() -> Unit)? = null,
)

/**
 * The light-mode tab-count button (board M3b). Dark always uses the style of the boards' dark rows.
 */
enum class TabCountVariant {
    /** 1: white glass like the address pill, thin grey edge, dark number. */
    Mirror,

    /** 2: light blue fill, no edge, blue number. */
    SoftTint,

    /** 3: no fill, 1.5 dp grey edge, grey number. */
    QuietOutline,
}

/** Final (owner, 2026-11-28): option 1. The others stay for the board comparison snapshots. */
val DefaultTabCountVariant = TabCountVariant.Mirror

val LocalTabCountVariant = compositionLocalOf { DefaultTabCountVariant }

/** The numbered square: 24 dp in the top bar, 26 dp in the tab switcher header. */
@Composable
fun TabCountBox(
    count: Int,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fontSize: Float = 11.5f,
) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(8.dp)
    var borderWidth = 1.dp
    var line = Color(0x33FFFFFF)
    var fill = Color(0x12FFFFFF)
    var ink = p.fg
    var shadow = Color.Transparent
    if (!RouterPageTheme.isDark) {
        when (LocalTabCountVariant.current) {
            TabCountVariant.Mirror -> {
                line = p.fg.copy(alpha = 0.14f)
                fill = Color(0xD9FFFFFF)
                shadow = p.fg.copy(alpha = 0.08f)
            }
            TabCountVariant.SoftTint -> {
                line = Color.Transparent
                fill = p.accent.copy(alpha = 0.12f)
                ink = p.accent
            }
            TabCountVariant.QuietOutline -> {
                borderWidth = 1.5.dp
                line = p.off
                fill = Color.Transparent
                ink = p.muted
            }
        }
    }
    Box(
        modifier = modifier
            .size(size)
            .cssShadow(shadow, blur = 2.dp, offsetY = 1.dp, shape = shape)
            .clip(shape)
            .background(fill)
            .border(borderWidth, line, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = rpStyle(if (count > 99) 9f else fontSize, ExtraBold, ink, ltr = true),
            maxLines = 1,
        )
    }
}

/** A 44 dp square button holding an icon, as every board header uses. */
@Composable
fun BarButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * The 56 dp glass header plus its 1 dp bottom line (57 dp together), extending behind the status
 * bar. The loading line sits on that bottom edge.
 */
@Composable
fun BoardHeader(
    modifier: Modifier = Modifier,
    startPadding: Dp = 4.dp,
    endPadding: Dp = 8.dp,
    spacing: Dp = 4.dp,
    loadingProgress: Float? = null,
    /** a full-width red line where the loading line runs */
    errorLine: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val p = RouterPageTheme.palette
    Box(
        modifier = modifier
            .fillMaxWidth()
            .loadingLine(if (errorLine) 1f else loadingProgress, if (errorLine) p.bad else p.accent)
            .background(if (RouterPageTheme.isLowRam) p.dialog else p.toolbar)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = startPadding, end = endPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(top = 56.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(p.glassLine),
        )
    }
}

/** `height: 2px; box-shadow: 0 0 8px accent, 0 0 2px accent`, drawn over the header's bottom edge. */
private fun Modifier.loadingLine(progress: Float?, color: Color): Modifier = if (progress == null) {
    this
} else {
    drawWithContent {
        drawContent()
        val height = 2.dp.toPx()
        val width = size.width * progress.coerceIn(0f, 1f)
        if (width <= 0f) return@drawWithContent
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        val top = size.height - height
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            drawIntoCanvas { canvas ->
                for (blur in floatArrayOf(8f, 2f)) {
                    val sigma = blur * density / 2f
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = color.toArgb()
                        maskFilter = BlurMaskFilter(
                            ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.1f),
                            BlurMaskFilter.Blur.NORMAL,
                        )
                    }
                    canvas.nativeCanvas.drawRect(left, top, left + width, size.height, paint)
                }
            }
        }
        drawRect(color, topLeft = Offset(left, top), size = Size(width, height))
    }
}

/** Back, address pill with its badge, tab count and ⋮. */
@Composable
fun BrowserTopBar(
    state: TopBarState,
    callbacks: TopBarCallbacks,
    modifier: Modifier = Modifier,
) {
    val p = RouterPageTheme.palette
    BoardHeader(
        modifier = modifier,
        startPadding = if (state.showBack) 2.dp else 12.dp,
        endPadding = 4.dp,
        spacing = if (state.showBack) 0.dp else 2.dp,
        loadingProgress = state.loadingProgress,
        errorLine = (state.pill as? AddressPillContent.Page)?.security == PageSecurity.Error,
    ) {
        if (state.showBack) {
            BarButton(stringResource(R.string.sa_back), callbacks.onBack) {
                SvgIcon(BoardGlyphs.Back, 20.dp, p.fg)
            }
        }
        val edit = state.addressEdit
        if (edit == null) {
            AddressBox(state.pill, callbacks, Modifier.weight(1f))
        } else {
            AddressEditor(edit, callbacks, Modifier.weight(1f))
        }
        BarButton(
            pluralStringResource(R.plurals.sa_open_tabs, state.tabCount, state.tabCount),
            callbacks.onTabs,
        ) {
            TabCountBox(state.tabCount)
        }
        BarButton(stringResource(R.string.sa_menu), callbacks.onMenu) {
            SvgIcon(BoardGlyphs.MoreVertical, 20.dp, p.fg)
        }
    }
}

/**
 * The pill while it is typed in: all of the address selected, the keyboard up with "Go". The
 * board's focused input: `field` fill and a 2 dp accent border.
 */
@Composable
private fun AddressEditor(text: String, callbacks: TopBarCallbacks, modifier: Modifier) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(20.dp)
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length))
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val label = stringResource(R.string.sa_address_hint)
    val style = rpStyle(14f, SemiBold, p.fg, ltr = true, align = TextAlign.Start)
    val cancel by rememberUpdatedState(callbacks.onAddressCancel)

    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    // one Back puts the keyboard away without telling the app: that cancels too
    val imeShown = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var hadIme by remember { mutableStateOf(false) }
    LaunchedEffect(imeShown) {
        if (imeShown) hadIme = true else if (hadIme) cancel()
    }

    BasicTextField(
        value = value,
        onValueChange = {
            value = it
            if (it.text != text) callbacks.onAddressChange(it.text)
        },
        modifier = modifier
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                val escape = event.key == Key.Escape
                if (escape && event.type == KeyEventType.KeyUp) cancel()
                escape
            }
            .semantics { contentDescription = label },
        textStyle = style,
        singleLine = true,
        cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { callbacks.onAddressGo() }),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(shape)
                    .background(p.dialog)
                    .background(p.field)
                    .border(2.dp, p.accent, shape)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.text.isEmpty()) {
                    Text(label, style = rpStyle(14f, Regular, p.muted), maxLines = 1)
                }
                inner()
            }
        },
    )
}

@Composable
private fun AddressBox(content: AddressPillContent, callbacks: TopBarCallbacks, modifier: Modifier) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    val shape = RoundedCornerShape(20.dp)
    val internal = content is AddressPillContent.Internal
    Row(
        modifier = modifier
            .height(40.dp)
            .cssShadow(board.pillShadow, blur = 2.dp, offsetY = 1.dp, shape = shape)
            .clip(shape)
            .background(if (RouterPageTheme.isLowRam) p.dialog else board.pill)
            .border(1.dp, board.pillLine, shape)
            .clickable(role = Role.Button, onClick = callbacks.onAddressClick)
            // CSS padding sits inside the 1 dp border
            .padding(horizontal = if (internal) 13.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (content) {
            is AddressPillContent.Start -> {
                SecurityBadge(PageSecurity.Local)
                PillText(stringResource(R.string.sa_address_hint), muted = true, strong = false, ltr = false)
            }
            is AddressPillContent.Page -> {
                val security = callbacks.onSecurityClick
                if (security == null) {
                    SecurityBadge(content.security)
                } else {
                    // the badge opens the diagnostics, the rest of the pill edits the address
                    val details = stringResource(R.string.sa_connection_details)
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(13.dp))
                            .clickable(role = Role.Button, onClickLabel = details, onClick = security),
                        contentAlignment = Alignment.Center,
                    ) {
                        SecurityBadge(content.security)
                    }
                }
                PillText(content.address, muted = false, strong = true, ltr = true)
            }
            is AddressPillContent.Internal -> {
                SvgIcon(BoardGlyphs.RouterSmall, 15.dp, p.accent)
                PillText(content.url, muted = true, strong = false, ltr = true)
            }
        }
    }
}

@Composable
private fun RowScope.PillText(text: String, muted: Boolean, strong: Boolean, ltr: Boolean) {
    val p = RouterPageTheme.palette
    Text(
        text = text,
        style = rpStyle(14f, if (strong) SemiBold else Regular, if (muted) p.muted else p.fg, ltr = ltr),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun SecurityBadge(security: PageSecurity) {
    val p = RouterPageTheme.palette
    val ink = when (security) {
        PageSecurity.Local -> p.accent
        PageSecurity.Error -> p.bad
        PageSecurity.Http, is PageSecurity.Tls -> p.warn
    }
    val fill = when (security) {
        PageSecurity.Local -> p.soft
        PageSecurity.Error -> p.badSoft
        PageSecurity.Http, is PageSecurity.Tls -> p.warnSoft
    }
    val label = when (security) {
        PageSecurity.Local -> stringResource(R.string.sa_badge_local)
        PageSecurity.Http -> stringResource(R.string.sa_badge_http)
        is PageSecurity.Tls -> stringResource(R.string.sa_badge_tls, security.version)
        PageSecurity.Error -> stringResource(R.string.rp_b_error_badge)
    }
    Row(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(fill)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (security == PageSecurity.Error) {
            Icon(BoardIcons.Close26, contentDescription = null, tint = ink, modifier = Modifier.size(11.dp))
        } else {
            SvgIcon(BoardGlyphs.Shield24, 11.dp, ink)
        }
        Text(label, style = rpStyle(10.5f, Bold, ink, tracking = 0.06f, ltr = true), maxLines = 1)
    }
}
