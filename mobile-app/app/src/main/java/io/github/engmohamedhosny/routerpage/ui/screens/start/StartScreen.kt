package io.github.engmohamedhosny.routerpage.ui.screens.start

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.HeroRouterImage
import io.github.engmohamedhosny.routerpage.ui.components.Medium
import io.github.engmohamedhosny.routerpage.ui.components.Router3DHero
import io.github.engmohamedhosny.routerpage.ui.components.RouterArt
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterPicture
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.components.bleedEnd
import io.github.engmohamedhosny.routerpage.ui.components.boardColors
import io.github.engmohamedhosny.routerpage.ui.components.cardShadowColor
import io.github.engmohamedhosny.routerpage.ui.components.chipFill
import io.github.engmohamedhosny.routerpage.ui.components.cssShadow
import io.github.engmohamedhosny.routerpage.ui.components.glassFill
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
import io.github.engmohamedhosny.routerpage.ui.components.tightLines
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** A quick-pick address under the field; [openedBefore] draws the clock. */
@Immutable
data class AddressChip(val ip: String, val openedBefore: Boolean = false)

/** A card of the "Your routers" strip. */
@Immutable
data class StartRouter(
    val id: String,
    val name: String,
    val ip: String,
    val image: RouterImage,
    val online: Boolean,
)

@Immutable
data class StartUiState(
    val tabCount: Int,
    val address: String = "",
    val chips: List<AddressChip> = emptyList(),
    val routers: List<StartRouter> = emptyList(),
    /** The router on top of the card (Settings › Appearance). */
    @param:DrawableRes val hero: Int = HeroRouterImage,
)

@Immutable
data class StartCallbacks(
    val topBar: TopBarCallbacks = TopBarCallbacks(),
    val onAddressChange: (String) -> Unit = {},
    val onOpen: () -> Unit = {},
    val onChip: (String) -> Unit = {},
    val onSeeAll: () -> Unit = {},
    val onRouter: (String) -> Unit = {},
)

/** The two sizes of board M3: 360x800 and the small 320x640 phone. */
private class StartSizes(
    val top: Dp,
    val cardSide: Dp,
    val padTop: Dp,
    val padSide: Dp,
    val heroTop: Dp,
    val heroWidth: Dp,
    val heroHeight: Dp,
    val title: Float,
    val sub: Float,
    val fieldHeight: Dp,
    val buttonHeight: Dp,
)

/**
 * Where the start page draws its router: the splash lands on exactly this rect. All from the top of
 * the page; [cardTop] is below the status bar.
 */
data class StartHeroSpec(
    /** the card's top: the 56 dp bar, its 1 dp line and the page's top padding */
    val cardTop: Dp,
    val cardSide: Dp,
    val cardPadTop: Dp,
    val cardMaxWidth: Dp,
    /** the hero's top, relative to [cardTop] (negative: it stands above the card) */
    val heroTop: Dp,
    val heroWidth: Dp,
    val heroHeight: Dp,
    /** the glow's centre, relative to [cardTop] */
    val glowCenter: Dp,
    val glowWidth: Dp,
    val glowHeight: Dp,
)

private fun sizesFor(width: Dp, height: Dp): StartSizes =
    if (width < 340.dp || height < 680.dp) Small320 else Regular360

/** [StartHeroSpec] of a start page that is [width] x [height], status bar included. */
fun startHeroSpec(width: Dp, height: Dp): StartHeroSpec {
    val sizes = sizesFor(width, height)
    return StartHeroSpec(
        cardTop = TopBarHeight + sizes.top,
        cardSide = sizes.cardSide,
        cardPadTop = sizes.padTop + 1.dp,
        cardMaxWidth = CardMaxWidth,
        heroTop = sizes.heroTop + 1.dp,
        heroWidth = sizes.heroWidth,
        heroHeight = sizes.heroHeight,
        glowCenter = GlowTop + GlowHeight / 2,
        glowWidth = GlowWidth,
        glowHeight = GlowHeight,
    )
}

/** Test tag of the hero slot. */
const val START_HERO_TAG = "start-hero"

private val TopBarHeight = 57.dp
private val CardMaxWidth = 420.dp
private val GlowTop = (-89).dp
private val GlowWidth = 340.dp
private val GlowHeight = 220.dp

private val Regular360 = StartSizes(96.dp, 16.dp, 112.dp, 18.dp, (-86).dp, 300.dp, 190.dp, 28f, 14f, 56.dp, 44.dp)
private val Small320 = StartSizes(70.dp, 12.dp, 84.dp, 14.dp, (-66).dp, 230.dp, 146.dp, 23f, 13f, 52.dp, 42.dp)

/**
 * Board M3: the start page, which is also every new tab.
 *
 * @param handOff only for the splash, which draws this page as its last layer: the page leaves the
 * hero slot empty (the splash is flying the router into it) and reports where its card is.
 */
@Composable
fun StartScreen(
    state: StartUiState,
    callbacks: StartCallbacks,
    modifier: Modifier = Modifier,
    handOff: ((LayoutCoordinates) -> Unit)? = null,
) {
    BoardBackground(modifier = modifier.fillMaxSize(), blobs = screenBlobs(380.dp)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sizes = sizesFor(maxWidth, maxHeight)
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding(),
            ) {
                BrowserTopBar(
                    TopBarState(AddressPillContent.Start, state.tabCount, showBack = false),
                    callbacks.topBar,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = sizes.top),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val column = Modifier
                        .widthIn(max = CardMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = sizes.cardSide)
                    OpenCard(state, callbacks, sizes, column, handOff)
                    if (state.routers.isNotEmpty()) {
                        YourRouters(state.routers, callbacks, column)
                    }
                }
                Footer()
            }
        }
    }
}

@Composable
private fun OpenCard(
    state: StartUiState,
    callbacks: StartCallbacks,
    sizes: StartSizes,
    modifier: Modifier,
    handOff: ((LayoutCoordinates) -> Unit)?,
) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(28.dp)
    val heroLabel = stringResource(R.string.sa_hero_cd)
    Box(modifier) {
        Box(
            Modifier
                .matchParentSize()
                .then(if (handOff == null) Modifier else Modifier.onGloballyPositioned(handOff))
                .cssShadow(cardShadowColor(), blur = 60.dp, offsetY = 30.dp, shape = shape)
                .clip(shape)
                .background(glassFill())
                .border(1.dp, p.glassLine, shape),
        )
        // the soft glow and the router stand above the card's top edge (padding box = 1 dp in)
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = GlowTop)
                .requiredSize(GlowWidth, GlowHeight)
                .drawBehind {
                    val radius = size.width / 2f
                    scale(1f, size.height / size.width, pivot = center) {
                        drawCircle(
                            Brush.radialGradient(
                                listOf(p.glow, p.glow.copy(alpha = 0f)),
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                        )
                    }
                },
        )
        if (handOff == null) {
            Router3DHero(
                state.hero,
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = sizes.heroTop + 1.dp)
                    .requiredSize(sizes.heroWidth, sizes.heroHeight)
                    .testTag(START_HERO_TAG),
                contentDescription = heroLabel,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = sizes.padSide + 1.dp,
                    end = sizes.padSide + 1.dp,
                    top = sizes.padTop + 1.dp,
                    bottom = sizes.padSide + 1.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.sa_start_title),
                style = rpStyle(sizes.title, ExtraBold, p.fg, tracking = -0.03f, line = 1.15f, align = TextAlign.Center),
                modifier = Modifier
                    .fillMaxWidth()
                    .tightLines(sizes.title, 1.15f),
            )
            Text(
                stringResource(R.string.sa_start_sub),
                style = rpStyle(sizes.sub, color = p.muted, line = 1.55f, align = TextAlign.Center),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            AddressField(state.address, callbacks, sizes)
            // discovery may find the first suggestion after the page is up
            AnimatedVisibility(
                visible = state.chips.isNotEmpty(),
                enter = expandVertically(tween(Motion.SCREEN, easing = Motion.Decelerate), clip = false) +
                    fadeIn(tween(Motion.SCREEN)),
                exit = shrinkVertically(tween(Motion.DIALOG_OUT), clip = false) + fadeOut(tween(Motion.DIALOG_OUT)),
            ) {
                Chips(state.chips, callbacks.onChip, sizes.padSide)
            }
        }
    }
}

@Composable
private fun AddressField(address: String, callbacks: StartCallbacks, sizes: StartSizes) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    val shape = RoundedCornerShape(16.dp)
    val style = rpStyle(15f, Medium, p.fg, ltr = true, align = TextAlign.Start)
    val label = stringResource(R.string.sa_address_hint)
    Row(
        modifier = Modifier
            .padding(top = 18.dp)
            .fillMaxWidth()
            .cssShadow(cardShadowColor(), blur = 30.dp, offsetY = 10.dp, shape = shape)
            .heightIn(min = sizes.fieldHeight)
            .clip(shape)
            .background(p.field)
            .border(1.dp, p.glassLine, shape)
            .padding(start = 15.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = address,
            onValueChange = callbacks.onAddressChange,
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = label },
            textStyle = style,
            singleLine = true,
            cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { callbacks.onOpen() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (address.isEmpty()) {
                        Text(
                            stringResource(R.string.sa_start_field_hint),
                            style = rpStyle(15f, Medium, p.fg.copy(alpha = 0.6f)),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        BoardButton(
            text = stringResource(R.string.sa_open),
            onClick = callbacks.onOpen,
            height = sizes.buttonHeight,
            radius = 12.dp,
            padding = 16.dp,
            trailing = { SvgIcon(BoardGlyphs.ArrowRight, 16.dp, board.btnFg) },
        )
    }
}

@Composable
private fun Chips(chips: List<AddressChip>, onChip: (String) -> Unit, bleed: Dp) {
    val p = RouterPageTheme.palette
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val label = stringResource(R.string.sa_chips_label)
    Row(
        modifier = Modifier
            .padding(top = 12.dp)
            .bleedEnd(bleed)
            .semantics { contentDescription = label }
            .fadeEnd(rtl)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val shape = RoundedCornerShape(10.dp)
        val before = stringResource(R.string.sa_chip_opened_before)
        chips.forEach { chip ->
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(shape)
                    .background(chipFill())
                    .border(1.dp, p.glassLine, shape)
                    .clickable(role = Role.Button) { onChip(chip.ip) }
                    .padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (chip.openedBefore) {
                    SvgIcon(
                        BoardGlyphs.Clock,
                        12.dp,
                        p.accent,
                        Modifier.semantics { contentDescription = before },
                    )
                }
                Text(chip.ip, style = rpStyle(13f, SemiBold, p.fg, ltr = true), maxLines = 1, softWrap = false)
            }
        }
        // room to scroll the last chip out of the fade
        Spacer(Modifier.width(40.dp))
    }
}

/** `mask-image: linear-gradient(to end, #000 78%, transparent)`. */
private fun Modifier.fadeEnd(rtl: Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Black,
                0.78f to Color.Black,
                1f to Color.Transparent,
                startX = if (rtl) size.width else 0f,
                endX = if (rtl) 0f else size.width,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun YourRouters(routers: List<StartRouter>, callbacks: StartCallbacks, column: Modifier) {
    val p = RouterPageTheme.palette
    Row(
        modifier = Modifier
            .padding(top = 18.dp)
            .then(column),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(R.string.sa_your_routers).uppercase(),
            style = rpStyle(11.5f, Bold, p.muted, tracking = 0.08f),
        )
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = callbacks.onSeeAll),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(stringResource(R.string.sa_see_all, routers.size), style = rpStyle(13f, Bold, p.accent))
            SvgIcon(BoardGlyphs.Chevron, 14.dp, p.accent)
        }
    }
    LazyRow(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(routers, key = { it.id }) { router -> MiniRouter(router) { callbacks.onRouter(router.id) } }
    }
}

@Composable
private fun MiniRouter(router: StartRouter, onClick: () -> Unit) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(16.dp)
    val description = stringResource(R.string.sa_open_router, router.name)
    Row(
        modifier = Modifier
            .width(156.dp)
            .heightIn(min = 62.dp)
            .clip(shape)
            .background(glassFill())
            .border(1.dp, p.glassLine, shape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // an offline router is the dimmed picture alone: no lights
        if (router.online) {
            RouterArt(router.image, Modifier.size(40.dp))
        } else {
            RouterPicture(router.image.res, Modifier.size(40.dp), alpha = 0.5f)
        }
        Column {
            Text(router.name, style = rpStyle(13f, Bold, p.fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (router.online) p.ok else p.off),
                )
                Text(router.ip, style = rpStyle(11.5f, color = p.muted, ltr = true), maxLines = 1)
            }
        }
    }
}

@Composable
private fun Footer() {
    val p = RouterPageTheme.palette
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (RouterPageTheme.isLowRam) p.dialog else p.glassChrome),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.glassLine),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(min = 34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            SvgIcon(BoardGlyphs.Shield22, 12.dp, p.accent)
            Text(stringResource(R.string.sa_start_foot), style = rpStyle(11.5f, color = p.muted), maxLines = 1)
        }
    }
}
