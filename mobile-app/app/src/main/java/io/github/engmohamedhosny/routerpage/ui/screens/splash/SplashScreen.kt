package io.github.engmohamedhosny.routerpage.ui.screens.splash

import android.graphics.BlurMaskFilter
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.app.Addresses
import io.github.engmohamedhosny.routerpage.ui.app.AppPrefs
import io.github.engmohamedhosny.routerpage.ui.components.BlobSpec
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.HeroRouterImage
import io.github.engmohamedhosny.routerpage.ui.components.Router3DHero
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.blurredDiskProfile
import io.github.engmohamedhosny.routerpage.ui.components.cardShadowColor
import io.github.engmohamedhosny.routerpage.ui.components.drawBlurredDisk
import io.github.engmohamedhosny.routerpage.ui.components.glassFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartHeroSpec
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartScreen
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartUiState
import io.github.engmohamedhosny.routerpage.ui.screens.start.startHeroSpec
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext

/** The splash animations of board M1b, and the owner's mix of two of them. */
enum class SplashConcept {
    /** The router lands in its start-page spot. */
    D,

    /** The loading line draws the browser. */
    E,

    /** Glass forms the name, then becomes the start card. */
    F,

    /** The owner's pick: F's opening, D's ending. */
    DF,
}

/** The one switch for the owner's pick (2026-11-28: D and F combined). */
val DefaultSplashConcept = SplashConcept.DF

/**
 * How long the app takes to play a concept, and where on the board's 4.2 s cycle (as a fraction) it
 * stops: D, F and DF have stopped moving by then, so the board's long hold is cut.
 */
@Immutable
data class SplashTimeline(val millis: Int, val end: Float)

fun splashTimeline(concept: SplashConcept): SplashTimeline = when (concept) {
    SplashConcept.DF -> SplashTimeline(2400, 0.80f)
    SplashConcept.D -> SplashTimeline(2300, 0.76f)
    SplashConcept.F -> SplashTimeline(2400, 0.80f)
    SplashConcept.E -> SplashTimeline(1400, 1f)
}

/** How long the end state stays when the phone has animations turned off. */
private const val REDUCED_MOTION_MILLIS = 300L

/** Test tag of the router that lands on the start page's hero. */
const val SPLASH_HERO_TAG = "splash-hero"

private const val BOARD_CYCLE_SECONDS = 4.2f

/** The most one frame moves the splash on. */
private const val MAX_FRAME_MILLIS = 50f

/**
 * Plays [timeline] frame by frame, none counting for more than [MAX_FRAME_MILLIS]: when the phone
 * stalls while the app starts, the splash waits instead of jumping over its middle (a plain tween
 * follows the clock, and could skip the router's whole flight).
 */
private suspend fun Animatable<Float, AnimationVector1D>.playSteadily(timeline: SplashTimeline) {
    val total = timeline.millis * (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f)
    var last = withFrameNanos { it }
    var played = 0f
    while (played < total) {
        val now = withFrameNanos { it }
        played += ((now - last) / 1_000_000f).coerceIn(0f, MAX_FRAME_MILLIS)
        last = now
        snapTo(timeline.end * (played / total).coerceAtMost(1f))
    }
    snapTo(timeline.end)
}

/** Returns once what is composed now has been drawn. */
private suspend fun awaitDrawnFrame() = repeat(2) { withFrameNanos {} }

/**
 * Plays [concept] once and calls [onFinished]. With animations turned off in the system settings it
 * shows the end state instead (the board's reduced-motion rule).
 *
 * D, F and DF end on the start page itself, drawn from [start], with the splash's router in the hero
 * slot; the router is the same WebView the start page then holds, so nothing jumps or reloads.
 *
 * @param hero the start page's router, which D and DF land on
 * @param start what the start page will show, or null when another screen follows (the first run)
 */
@Composable
fun SplashScreen(
    modifier: Modifier = Modifier,
    concept: SplashConcept = DefaultSplashConcept,
    @DrawableRes hero: Int = HeroRouterImage,
    start: StartUiState? = rememberSplashEnd(hero),
    onFinished: () -> Unit = {},
) {
    val resolver = LocalContext.current.contentResolver
    val reduced = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val timeline = splashTimeline(concept)
    val time = remember(concept) { Animatable(if (reduced) timeline.end else 0f) }
    val finished = rememberUpdatedState(onFinished)
    // The start page and the 3D router's WebView are slow to make: the first frame goes without
    // them, so that it follows the system's splash at once, and the clock starts after them.
    var warm by remember(concept) { mutableStateOf(reduced) }
    LaunchedEffect(concept) {
        if (reduced) {
            delay(REDUCED_MOTION_MILLIS)
        } else {
            awaitDrawnFrame()
            warm = true
            awaitDrawnFrame()
            time.playSteadily(timeline)
        }
        finished.value()
    }
    Box(modifier.fillMaxSize()) {
        SplashFrame(concept, { time.value }, hero = hero, start = start, warm = warm)
        // nothing under the splash may be touched while it plays
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                },
        )
    }
}

/** The start page as it will first look: no saved-router strip, which only the app knows. */
@Composable
private fun rememberSplashEnd(@DrawableRes hero: Int): StartUiState? {
    val context = LocalContext.current
    return remember(hero) {
        val prefs = AppPrefs(context.applicationContext)
        if (!prefs.onboardingDone) {
            null
        } else {
            StartUiState(tabCount = 1, chips = Addresses.chips(prefs.recents, emptyList()), hero = hero)
        }
    }
}

/**
 * One moment of [concept]; [time] runs from 0 to 1 over the board's cycle.
 *
 * @param warm false for the very first frames: no start page and no router yet
 */
@Composable
fun SplashFrame(
    concept: SplashConcept,
    time: () -> Float,
    modifier: Modifier = Modifier,
    @DrawableRes hero: Int = HeroRouterImage,
    start: StartUiState? = null,
    warm: Boolean = true,
) {
    val colors = splashColors()
    val name = stringResource(R.string.app_name)
    val root = modifier
        .fillMaxSize()
        .semantics { contentDescription = name }
    when (concept) {
        SplashConcept.D -> RouterLands(time, colors, hero, start, warm, root)
        SplashConcept.E -> LineDrawsBrowser(time, colors, root)
        SplashConcept.F -> GlassBecomesCard(time, colors, hero, start, warm, root)
        SplashConcept.DF -> GlassLandsRouter(time, colors, hero, start, warm, root)
    }
}

/** Board M1b's per-mode values that are not desktop tokens. */
@Immutable
private data class SplashColors(
    val blobA: Color,
    val blobB: Color,
    val strongBlobA: Color,
    val strongBlobB: Color,
    val shadow: Color,
    val pill: Color,
    val pillLine: Color,
    val skeleton: Color,
    val skeletonHigh: Color,
)

@Composable
@ReadOnlyComposable
private fun splashColors(): SplashColors {
    val p = RouterPageTheme.palette
    return if (RouterPageTheme.isDark) {
        SplashColors(
            blobA = p.blobA,
            blobB = p.blobB,
            strongBlobA = Color(0x424696D2),
            strongBlobB = Color(0x38788296),
            shadow = Color(0x80000000),
            pill = Color(0x0DFFFFFF),
            pillLine = Color(0x24FFFFFF),
            skeleton = Color(0x12FFFFFF),
            skeletonHigh = Color(0x24FFFFFF),
        )
    } else {
        SplashColors(
            blobA = p.blobA,
            blobB = p.blobB,
            strongBlobA = Color(0x5740AAEB),
            strongBlobB = Color(0x4200C4CC),
            shadow = Color(0x1F14325A),
            pill = Color(0xCCFFFFFF),
            pillLine = Color(0x1C0F1B2A),
            skeleton = Color(0x1A0F1B2A),
            skeletonHigh = Color(0x2E0F1B2A),
        )
    }
}

// ------------------------------------------------------------------ keyframes

private val Ease: Easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private val Settle: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private val Land: Easing = CubicBezierEasing(0.22f, 0.8f, 0.2f, 1f)
private val Draw: Easing = CubicBezierEasing(0.6f, 0f, 0.2f, 1f)
private val Morph: Easing = CubicBezierEasing(0.65f, 0f, 0.25f, 1f)

/** CSS `@keyframes` for one property: [keys] are (fraction, value), eased between neighbours. */
private fun at(t: Float, easing: Easing, vararg keys: Pair<Float, Float>): Float {
    if (t <= keys.first().first) return keys.first().second
    for (i in 1 until keys.size) {
        val (end, to) = keys[i]
        if (t <= end) {
            val (start, from) = keys[i - 1]
            return if (end == start) to else lerp(from, to, easing.transform((t - start) / (end - start)))
        }
    }
    return keys.last().second
}

/** 0 before [start], 1 after [end], eased between. */
private fun ramp(t: Float, easing: Easing, start: Float, end: Float): Float =
    if (t <= start) 0f else if (t >= end) 1f else easing.transform((t - start) / (end - start))

/** Fades in while sliding from [dy] dp (and from [fromScale]) between [start] and [end]. */
private fun Modifier.enter(
    time: () -> Float,
    start: Float,
    end: Float,
    dy: Float = 0f,
    fromScale: Float = 1f,
    easing: Easing = Ease,
): Modifier = graphicsLayer {
    val progress = ramp(time(), easing, start, end)
    alpha = progress
    translationY = dy.dp.toPx() * (1f - progress)
    val scale = lerp(fromScale, 1f, progress)
    scaleX = scale
    scaleY = scale
}

@Composable
private fun statusBarHeight(): Dp = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }

// ------------------------------------------------------------------ the start page at the end

/** Where the start page's card is, in this splash's own coordinates. */
private class CardPlace {
    var bounds by mutableStateOf<Rect?>(null)
    var origin = Offset.Zero
}

private fun Modifier.originOf(card: CardPlace): Modifier = onGloballyPositioned { card.origin = it.positionInRoot() }

/** The real start page as the splash's last layer, fading in as [reveal] says. */
@Composable
private fun StartLayer(start: StartUiState?, card: CardPlace, reveal: () -> Float) {
    if (start == null) return
    StartScreen(
        start,
        StartCallbacks(),
        Modifier
            .graphicsLayer { alpha = reveal() }
            // it is a picture of the next screen, not that screen yet
            .clearAndSetSemantics {},
        handOff = { card.bounds = it.boundsInRoot().translate(-card.origin.x, -card.origin.y) },
    )
}

// ------------------------------------------------------------------ the router landing

/** Board D's router before it moves: its centre and the height of its picture (170 x 1.25). */
private val LandFromCenter = 351.dp
private val LandFromHeight = 212.5.dp

/** Board D's glow before it moves. */
private val GlowFromCenter = 356.dp
private val GlowFromWidth = 300.dp
private val GlowFromHeight = 240.dp

/**
 * The glow and the router, moving from board D's pose to the exact rect of the start page's hero
 * ([progress] 0 to 1), so that the hand-off does not jump.
 *
 * @param glowAlpha the splash's own glow, which gives way to the start page's
 * @param rise D's first slide up, in dp
 * @param fromScale the size at progress 0, as a multiple of the hero's
 */
@Composable
private fun BoxScope.LandingRouter(
    @DrawableRes hero: Int,
    spec: StartHeroSpec,
    statusBar: Dp,
    alpha: () -> Float,
    progress: () -> Float,
    glowAlpha: () -> Float,
    rise: () -> Float = { 0f },
    fromCenter: Dp = statusBar + LandFromCenter,
    fromScale: Float = LandFromHeight / spec.heroHeight,
) {
    val glow = RouterPageTheme.palette.glow
    val cardTop = statusBar + spec.cardTop
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val strength = glowAlpha()
                if (strength <= 0f) return@drawBehind
                val p = progress()
                val width = lerp(GlowFromWidth.toPx(), spec.glowWidth.toPx(), p)
                val height = lerp(GlowFromHeight.toPx(), spec.glowHeight.toPx(), p)
                val from = (statusBar + GlowFromCenter).toPx() + rise().dp.toPx()
                val centre = Offset(size.width / 2f, lerp(from, (cardTop + spec.glowCenter).toPx(), p))
                scale(1f, height / width, pivot = centre) {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(glow, glow.copy(alpha = 0f)),
                            center = centre,
                            radius = width / 2f,
                        ),
                        radius = width / 2f,
                        center = centre,
                        alpha = strength,
                    )
                }
            },
    )
    val endTop = cardTop + spec.heroTop
    val endCentre = endTop + spec.heroHeight / 2
    Router3DHero(
        hero,
        Modifier
            .align(Alignment.TopCenter)
            .offset(y = endTop)
            .requiredSize(spec.heroWidth, spec.heroHeight)
            .graphicsLayer {
                val p = progress()
                // never quite zero: a WebView that is not drawn would not get its first frame ready
                this.alpha = alpha().coerceAtLeast(0.004f)
                translationY = lerp((fromCenter - endCentre).toPx(), 0f, p) + rise().dp.toPx()
                scaleX = lerp(fromScale, 1f, p)
                scaleY = scaleX
            }
            .testTag(SPLASH_HERO_TAG),
        flying = true,
    )
}

// ------------------------------------------------------------------ D

private fun blobs(a: Color, b: Color) = listOf(
    BlobSpec(340.dp, 380.dp, (-170).dp, atEnd = false, blur = 70.dp, color = a),
    BlobSpec(300.dp, (-80).dp, (-150).dp, atEnd = true, blur = 80.dp, color = b),
)

/** The router rises, holds, then flies into its slot while the start page fades in under it. */
@Composable
private fun RouterLands(
    time: () -> Float,
    colors: SplashColors,
    @DrawableRes hero: Int,
    start: StartUiState?,
    warm: Boolean,
    modifier: Modifier,
) {
    val card = remember { CardPlace() }
    BoardBackground(modifier.originOf(card), blobs(colors.blobA, colors.blobB)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val spec = startHeroSpec(maxWidth, maxHeight)
            val statusBar = statusBarHeight()
            val reveal = { ramp(time(), Ease, 0.52f, 0.72f) }
            if (warm) StartLayer(start, card, reveal)
            val alpha = { ramp(time(), Land, 0f, 0.22f) }
            if (warm) LandingRouter(
                hero = hero,
                spec = spec,
                statusBar = statusBar,
                alpha = alpha,
                progress = { ramp(time(), Land, 0.40f, 0.62f) },
                glowAlpha = { alpha() * if (start == null) 1f else 1f - reveal() },
                rise = { lerp(40f, 0f, ramp(time(), Land, 0f, 0.22f)) },
            )
        }
    }
}

// ------------------------------------------------------------------ E

/** A shimmering placeholder bar. */
@Composable
private fun Skeleton(
    time: () -> Float,
    colors: SplashColors,
    width: Dp,
    height: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(width, height)
            .clip(RoundedCornerShape(radius))
            .drawBehind {
                val period = 2f * size.width
                val shift = period * (time() % 1f)
                drawRect(
                    Brush.linearGradient(
                        0f to colors.skeleton,
                        0.5f to colors.skeletonHigh,
                        1f to colors.skeleton,
                        start = Offset(shift, 0f),
                        end = Offset(shift + period, 0f),
                        tileMode = TileMode.Repeated,
                    ),
                )
            },
    )
}

@Composable
private fun LineDrawsBrowser(time: () -> Float, colors: SplashColors, modifier: Modifier) {
    val p = RouterPageTheme.palette
    BoardBackground(modifier, blobs(colors.blobA, colors.blobB)) {
        Box(
            Modifier
                .enter(time, 0.24f, 0.38f)
                .fillMaxWidth()
                .height(56.dp)
                .background(p.toolbar),
        )
        val pill = RoundedCornerShape(20.dp)
        Box(
            Modifier
                .padding(start = 12.dp, end = 44.dp, top = 8.dp)
                .graphicsLayer {
                    val progress = ramp(time(), Settle, 0.28f, 0.44f)
                    alpha = progress
                    scaleX = lerp(0.2f, 1f, progress)
                }
                .fillMaxWidth()
                .height(40.dp)
                .clip(pill)
                .background(colors.pill)
                .border(1.dp, colors.pillLine, pill),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(end = 12.dp, top = 16.dp)
                .enter(time, 0.24f, 0.38f)
                .size(24.dp)
                .border(1.dp, colors.pillLine, RoundedCornerShape(8.dp)),
        )
        // the loading line, growing from the middle
        Box(
            Modifier
                .padding(top = 55.dp)
                .fillMaxWidth()
                .height(2.dp)
                .graphicsLayer {
                    scaleX = ramp(time(), Draw, 0f, 0.26f)
                    transformOrigin = TransformOrigin.Center
                }
                .glowRect(p.accent, listOf(10f, 2f)),
        )
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 49.dp)
                .graphicsLayer {
                    val t = time()
                    alpha = at(t, Ease, 0f to 0f, 0.08f to 1f, 0.26f to 0f)
                    scaleX = at(t, Ease, 0f to 0.4f, 0.08f to 1f, 0.26f to 2.4f)
                    scaleY = scaleX
                }
                .size(14.dp)
                .glowCircle(p.accent, 16f),
        )
        val cardShape = RoundedCornerShape(28.dp)
        Column(
            modifier = Modifier
                .padding(start = 14.dp, end = 14.dp, top = 152.dp)
                .enter(time, 0.40f, 0.58f, dy = 30f, easing = Settle)
                .fillMaxWidth()
                .height(300.dp)
                .clip(cardShape)
                .background(p.glass)
                .border(1.dp, p.glassLine, cardShape)
                .padding(top = 41.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SvgIcon(BoardGlyphs.appMark(1.8f), 56.dp, p.accent, Modifier.enter(time, 0.50f, 0.64f, dy = 10f))
            Skeleton(time, colors, 190.dp, 16.dp, 8.dp, Modifier.padding(top = 14.dp))
            Skeleton(time, colors, 220.dp, 9.dp, 5.dp)
            // the field: 264x50 plus its 1 dp border
            val field = RoundedCornerShape(16.dp)
            Box(
                Modifier
                    .padding(top = 12.dp)
                    .size(266.dp, 52.dp)
                    .clip(field)
                    .background(p.field)
                    .border(1.dp, p.glassLine, field),
            )
        }
        Row(
            Modifier
                .padding(top = 472.dp)
                .enter(time, 0.52f, 0.68f, dy = 16f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val shape = RoundedCornerShape(16.dp)
            repeat(2) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(60.dp)
                        .clip(shape)
                        .background(p.glass)
                        .border(1.dp, p.glassLine, shape),
                )
            }
        }
    }
}

/** `box-shadow: 0 0 Bpx color` for each blur, then the shape itself. */
private fun Modifier.glowRect(color: Color, blurs: List<Float>): Modifier = drawBehind {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        drawIntoCanvas { canvas ->
            blurs.forEach { canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, glowPaint(color, it * density)) }
        }
    }
    drawRect(color)
}

private fun Modifier.glowCircle(color: Color, blur: Float): Modifier = drawBehind {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawCircle(center.x, center.y, size.width / 2f, glowPaint(color, blur * density))
        }
    }
    drawCircle(color)
}

private fun glowPaint(color: Color, cssBlurPx: Float) =
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        maskFilter = BlurMaskFilter(
            ((cssBlurPx / 2f - 0.5f) / 0.57735f).coerceAtLeast(0.1f),
            BlurMaskFilter.Blur.NORMAL,
        )
    }

// ------------------------------------------------------------------ F and DF

/** F's two blobs, which swell in, the second 0.15 s behind, and leave as the page arrives. */
@Composable
private fun FormingBlobs(time: () -> Float, colors: SplashColors) {
    val profileA = remember { blurredDiskProfile(180f, 60f) }
    val profileB = remember { blurredDiskProfile(160f, 70f) }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                fun blob(t: Float, centerX: Float, centerY: Float, radius: Float, sigma: Float, color: Color, profile: FloatArray) {
                    val progress = ramp(t, Ease, 0f, 0.30f)
                    val grow = lerp(0.6f, 1f, progress)
                    drawBlurredDisk(
                        Offset(centerX, centerY),
                        radius.dp.toPx() * grow,
                        sigma.dp.toPx() * grow,
                        color.copy(alpha = color.alpha * progress),
                        profile,
                    )
                }
                val t = time()
                // A: 360 dp at left -140, top 340; B: 320 dp at right -130, top 60
                blob(t, 40.dp.toPx(), 520.dp.toPx(), 180f, 60f, colors.strongBlobA, profileA)
                blob(
                    (t - 0.15f / BOARD_CYCLE_SECONDS).coerceAtLeast(0f),
                    size.width - 30.dp.toPx(),
                    220.dp.toPx(),
                    160f,
                    70f,
                    colors.strongBlobB,
                    profileB,
                )
            },
    )
}

/** F: glass forms the name, then grows into the start card; the router appears in its slot. */
@Composable
private fun GlassBecomesCard(
    time: () -> Float,
    colors: SplashColors,
    @DrawableRes hero: Int,
    start: StartUiState?,
    warm: Boolean,
    modifier: Modifier,
) {
    val p = RouterPageTheme.palette
    val card = remember { CardPlace() }
    BoxWithConstraints(modifier.originOf(card).background(p.bg).clipToBounds()) {
        val spec = startHeroSpec(maxWidth, maxHeight)
        val statusBar = statusBarHeight()
        val reveal = { ramp(time(), Ease, 0.58f, 0.76f) }
        FormingBlobs(time, colors)
        if (warm) StartLayer(start, card, reveal)
        GlassPane(time, colors, spec, statusBar, card, if (start == null) ({ 0f }) else reveal)
        val appear = { ramp(time(), Settle, 0.56f, 0.74f) }
        if (warm) LandingRouter(
            hero = hero,
            spec = spec,
            statusBar = statusBar,
            alpha = appear,
            progress = { 1f },
            glowAlpha = { appear() * if (start == null) 1f else 1f - reveal() },
            rise = { lerp(14f, 0f, appear()) },
        )
    }
}

/**
 * F's opening (blobs, the glass pane, the name spreading in) and D's ending: the name fades, the
 * router lands on the start page's hero while the pane grows into the start card, and the start page
 * comes up under them. D's keyframes run 4 % later here, so that its landing (40-62 %) is exactly
 * the pane's growth (44-66 %). Unlike F, the pane and the name are there from the first frame, so
 * that no empty screen follows the system's splash.
 */
@Composable
private fun GlassLandsRouter(
    time: () -> Float,
    colors: SplashColors,
    @DrawableRes hero: Int,
    start: StartUiState?,
    warm: Boolean,
    modifier: Modifier,
) {
    val p = RouterPageTheme.palette
    val card = remember { CardPlace() }
    BoxWithConstraints(modifier.originOf(card).background(p.bg).clipToBounds()) {
        val spec = startHeroSpec(maxWidth, maxHeight)
        val statusBar = statusBarHeight()
        val reveal = { ramp(time(), Ease, 0.60f, 0.78f) }
        FormingBlobs(time, colors)
        if (warm) StartLayer(start, card, reveal)
        GlassPane(time, colors, spec, statusBar, card, if (start == null) ({ 0f }) else reveal, formed = true)
        val alpha = { ramp(time(), Ease, 0.44f, 0.54f) }
        if (warm) LandingRouter(
            hero = hero,
            spec = spec,
            statusBar = statusBar,
            alpha = alpha,
            progress = { ramp(time(), Morph, 0.44f, 0.66f) },
            glowAlpha = { alpha() * if (start == null) 1f else 1f - reveal() },
        )
    }
}

/**
 * The pane that forms around the name, then grows into the start card. All of it is drawn, not laid
 * out: a frame of the animation redraws this one canvas and recomposes nothing.
 *
 * @param gone how far the real card has taken over
 * @param formed the pane and the name are there from the start, instead of fading in
 */
@Composable
private fun GlassPane(
    time: () -> Float,
    colors: SplashColors,
    spec: StartHeroSpec,
    statusBar: Dp,
    card: CardPlace,
    gone: () -> Float,
    formed: Boolean = false,
) {
    val p = RouterPageTheme.palette
    val fill = glassFill()
    val endShadow = cardShadowColor()
    val name = stringResource(R.string.app_name)
    val measurer = rememberTextMeasurer()
    val style = rpStyle(19f, ExtraBold, p.fg)
    val word = remember(name, style) { measurer.measure(name, style, maxLines = 1, softWrap = false) }
    val letters = remember(name, style) {
        name.map { measurer.measure(it.toString(), style, maxLines = 1, softWrap = false) }
    }
    val mark = remember {
        BoardGlyphs.appMark(2.2f).layers.map { PathParser().parsePathString(it.d).toPath() to (it.stroke ?: 2.2f) }
    }
    val shadowPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val outline = remember { Path() }

    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = (if (formed) 1f else ramp(time(), Morph, 0.08f, 0.26f)) * (1f - gone())
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        val t = time()
        val grow = ramp(t, Morph, 0.44f, 0.66f)
        // board F: left/right 70, top 286, 140 high plus the border
        val from = Rect(70.dp.toPx(), (statusBar + 286.dp).toPx(), size.width - 70.dp.toPx(), (statusBar + 428.dp).toPx())
        val to = card.bounds ?: fallbackCard(spec, statusBar)
        val rect = Rect(
            lerp(from.left, to.left, grow),
            lerp(from.top, to.top, grow),
            lerp(from.right, to.right, grow),
            lerp(from.bottom, to.bottom, grow),
        )
        val radius = lerp(36f, 28f, grow).dp.toPx()

        // CSS box-shadow 0 30px 60px, painted outside the pane only
        val shadow = androidx.compose.ui.graphics.lerp(colors.shadow, endShadow, grow)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && shadow.alpha > 0f) {
            outline.rewind()
            outline.addRoundRect(RoundRect(rect, CornerRadius(radius)))
            val blur = 30.dp.toPx()
            shadowPaint.color = shadow.toArgb()
            shadowPaint.maskFilter = ShadowBlur.of((blur - 0.5f) / 0.57735f)
            clipPath(outline, ClipOp.Difference) {
                drawIntoCanvas {
                    it.nativeCanvas.drawRoundRect(
                        rect.left, rect.top + blur, rect.right, rect.bottom + blur, radius, radius, shadowPaint,
                    )
                }
            }
        }
        drawRoundRect(fill, rect.topLeft, rect.size, CornerRadius(radius))
        val half = 0.5.dp.toPx()
        drawRoundRect(
            p.glassLine,
            Offset(rect.left + half, rect.top + half),
            Size(rect.width - 2 * half, rect.height - 2 * half),
            CornerRadius(radius - half),
            style = Stroke(2 * half),
        )

        // the icon and the name, the letters drawing together from .35em (.16em when [formed]) to -.01em
        val words = at(t, Ease, 0.14f to if (formed) 1f else 0f, 0.32f to 1f, 0.44f to 1f, 0.54f to 0f)
        if (words <= 0f) return@Canvas
        val spread = if (formed) 0.16f else 0.35f
        val extra = lerp(spread, -0.01f, ramp(t, Ease, if (formed) 0f else 0.14f, 0.32f)) * 19.sp.toPx()
        val icon = 22.dp.toPx()
        val gap = 8.dp.toPx()
        val textWidth = word.size.width + extra * name.length
        var x = rect.center.x - (icon + gap + textWidth) / 2f
        translate(x, rect.center.y - icon / 2f) {
            scale(icon / 24f, pivot = Offset.Zero) {
                mark.forEach { (path, stroke) ->
                    drawPath(path, p.accent, alpha = words, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
        x += icon + gap
        val y = rect.center.y - word.size.height / 2f
        letters.forEachIndexed { index, letter ->
            drawText(
                letter,
                topLeft = Offset(x + word.getHorizontalPosition(index, usePrimaryDirection = true) + extra * index, y),
                alpha = words,
            )
        }
    }
}

/** The start card when there is no start page to measure it on (the first run). */
private fun DrawScope.fallbackCard(spec: StartHeroSpec, statusBar: Dp): Rect {
    val width = minOf(size.width, spec.cardMaxWidth.toPx()) - 2 * spec.cardSide.toPx()
    val left = (size.width - width) / 2f
    val top = (statusBar + spec.cardTop).toPx()
    return Rect(left, top, left + width, top + 302.dp.toPx())
}

/** The pane's shadow filter, made once: its blur does not change while the pane grows. */
private object ShadowBlur {
    private var radius = 0f
    private var filter: BlurMaskFilter? = null

    fun of(next: Float): BlurMaskFilter {
        filter?.let { if (radius == next) return it }
        radius = next
        return BlurMaskFilter(next, BlurMaskFilter.Blur.NORMAL).also { filter = it }
    }
}
