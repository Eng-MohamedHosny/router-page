package io.github.engmohamedhosny.routerpage.ui.screens.splash

import android.graphics.BlurMaskFilter
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BlobSpec
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.HeroRouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterPicture
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.blurredDiskProfile
import io.github.engmohamedhosny.routerpage.ui.components.cssShadow
import io.github.engmohamedhosny.routerpage.ui.components.drawBlurredDisk
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartHeroSpec
import io.github.engmohamedhosny.routerpage.ui.screens.start.startHeroSpec
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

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

/** The app plays one cycle of the board's 4.2 s loop in this time. */
const val SPLASH_MILLIS = 1400

/** DF has the most to show. */
const val SPLASH_DF_MILLIS = 1500

/** How long the end state stays when the phone has animations turned off. */
private const val REDUCED_MOTION_MILLIS = 300L

/** Test tag of the router that lands on the start page's hero. */
const val SPLASH_HERO_TAG = "splash-hero"

private const val BOARD_CYCLE_SECONDS = 4.2f

/**
 * Plays [concept] once and calls [onFinished]. With animations turned off in the system settings it
 * shows the end state instead (the board's reduced-motion rule).
 *
 * @param hero the start page's router, which D and DF land on
 */
@Composable
fun SplashScreen(
    modifier: Modifier = Modifier,
    concept: SplashConcept = DefaultSplashConcept,
    @DrawableRes hero: Int = HeroRouterImage,
    onFinished: () -> Unit = {},
) {
    val resolver = LocalContext.current.contentResolver
    val reduced = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val time = remember(concept) { Animatable(if (reduced) 1f else 0f) }
    val finished = rememberUpdatedState(onFinished)
    LaunchedEffect(concept) {
        if (reduced) {
            delay(REDUCED_MOTION_MILLIS)
        } else {
            val millis = if (concept == SplashConcept.DF) SPLASH_DF_MILLIS else SPLASH_MILLIS
            time.animateTo(1f, tween(millis, easing = LinearEasing))
        }
        finished.value()
    }
    SplashFrame(concept, { time.value }, modifier, hero)
}

/** One moment of [concept]; [time] runs from 0 to 1 over the board's cycle. */
@Composable
fun SplashFrame(
    concept: SplashConcept,
    time: () -> Float,
    modifier: Modifier = Modifier,
    @DrawableRes hero: Int = HeroRouterImage,
) {
    val colors = splashColors()
    val name = stringResource(R.string.app_name)
    val root = modifier
        .fillMaxSize()
        .semantics { contentDescription = name }
    when (concept) {
        SplashConcept.D -> RouterLands(time, colors, hero, root)
        SplashConcept.E -> LineDrawsBrowser(time, colors, root)
        SplashConcept.F -> GlassBecomesCard(time, colors, root)
        SplashConcept.DF -> GlassLandsRouter(time, colors, hero, root)
    }
}

/** Board M1b's per-mode values that are not desktop tokens. */
@Immutable
private data class SplashColors(
    val blobA: Color,
    val blobB: Color,
    val strongBlobA: Color,
    val strongBlobB: Color,
    val glow: Color,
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
            glow = Color(0x295CC6FF),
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
            glow = Color(0x3840AAEB),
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

/** Fades in while sliding from [dy] dp (and from [fromScale]) between [start] and [end]. */
private fun Modifier.enter(
    time: () -> Float,
    start: Float,
    end: Float,
    dy: Float = 0f,
    fromScale: Float = 1f,
    easing: Easing = Ease,
): Modifier = graphicsLayer {
    val progress = at(time(), easing, start to 0f, end to 1f)
    alpha = progress
    translationY = dy.dp.toPx() * (1f - progress)
    val scale = lerp(fromScale, 1f, progress)
    scaleX = scale
    scaleY = scale
}

// ------------------------------------------------------------------ shared skeleton pieces

private fun blobs(a: Color, b: Color) = listOf(
    BlobSpec(340.dp, 380.dp, (-170).dp, atEnd = false, blur = 70.dp, color = a),
    BlobSpec(300.dp, (-80).dp, (-150).dp, atEnd = true, blur = 80.dp, color = b),
)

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

/** The field-shaped box of the skeleton card: 264x50 plus its 1 dp border. */
@Composable
private fun SkeletonField(modifier: Modifier = Modifier) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .padding(top = 12.dp)
            .size(266.dp, 52.dp)
            .clip(shape)
            .background(p.field)
            .border(1.dp, p.glassLine, shape),
    )
}

@Composable
private fun SkeletonText(time: () -> Float, colors: SplashColors) {
    Skeleton(time, colors, 190.dp, 16.dp, 8.dp)
    Skeleton(time, colors, 220.dp, 9.dp, 5.dp)
}

/** The skeleton start-page top bar: the address pill and the tab-count square. */
@Composable
private fun SkeletonBar(colors: SplashColors, modifier: Modifier, topInset: Dp = 0.dp) {
    val p = RouterPageTheme.palette
    Column(
        modifier
            .fillMaxWidth()
            .background(p.toolbar)
            // under the status bar, like the real one
            .padding(top = topInset),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val pill = RoundedCornerShape(20.dp)
            Box(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(pill)
                    .background(colors.pill)
                    .border(1.dp, colors.pillLine, pill),
            )
            Box(
                Modifier
                    .size(26.dp)
                    .border(1.dp, colors.pillLine, RoundedCornerShape(8.dp)),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.glassLine),
        )
    }
}

/** The two placeholder cards of the "Your routers" strip. */
@Composable
private fun SkeletonStrip(modifier: Modifier) {
    val p = RouterPageTheme.palette
    Row(
        modifier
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

/** A glass card 14 dp from both sides, [top] dp down. */
@Composable
private fun SkeletonCard(
    top: Dp,
    height: Dp,
    paddingTop: Dp,
    modifier: Modifier,
    side: Dp = 14.dp,
    content: @Composable () -> Unit,
) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .padding(start = side, end = side, top = top)
            .then(modifier)
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(p.glass)
            .border(1.dp, p.glassLine, shape)
            .padding(top = paddingTop + 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

// ------------------------------------------------------------------ the router landing

/** Board D's router before it moves: its centre and the height of its picture (170 x 1.25). */
private val LandFromCenter = 351.dp
private val LandFromHeight = 212.5.dp

/** Board D's glow before it moves. */
private val GlowFromCenter = 356.dp
private val GlowFromWidth = 300.dp
private val GlowFromHeight = 240.dp

@Composable
private fun statusBarHeight(): Dp = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }

/**
 * The glow and the router, moving from board D's pose to the exact rect of the start page's hero
 * ([progress] 0 to 1), so that the hand-off does not jump.
 *
 * @param rise D's first slide up, in dp
 */
@Composable
private fun BoxScope.LandingRouter(
    @DrawableRes hero: Int,
    spec: StartHeroSpec,
    statusBar: Dp,
    alpha: () -> Float,
    progress: () -> Float,
    rise: () -> Float = { 0f },
) {
    val glow = RouterPageTheme.palette.glow
    val cardTop = statusBar + spec.cardTop
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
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
                        alpha = alpha(),
                    )
                }
            },
    )
    val endTop = cardTop + spec.heroTop
    val endCentre = endTop + spec.heroHeight / 2
    val startScale = LandFromHeight / spec.heroHeight
    // TODO(plan §8): turntable frames of the router instead of the still
    RouterPicture(
        hero,
        Modifier
            .align(Alignment.TopCenter)
            .offset(y = endTop)
            .requiredSize(spec.heroWidth, spec.heroHeight)
            .graphicsLayer {
                val p = progress()
                this.alpha = alpha()
                translationY = lerp((statusBar + LandFromCenter - endCentre).toPx(), 0f, p) + rise().dp.toPx()
                scaleX = lerp(startScale, 1f, p)
                scaleY = scaleX
            }
            .testTag(SPLASH_HERO_TAG),
    )
}

// ------------------------------------------------------------------ D

@Composable
private fun RouterLands(time: () -> Float, colors: SplashColors, @DrawableRes hero: Int, modifier: Modifier) {
    BoardBackground(modifier, blobs(colors.blobA, colors.blobB)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val spec = startHeroSpec(maxWidth, maxHeight)
            val statusBar = statusBarHeight()
            val cardTop = statusBar + spec.cardTop
            SkeletonBar(colors, Modifier.enter(time, 0.50f, 0.62f, dy = -8f), topInset = statusBar)
            SkeletonCard(
                top = cardTop,
                height = 270.dp,
                paddingTop = spec.cardPadTop - 1.dp,
                modifier = Modifier.enter(time, 0.52f, 0.66f, dy = 24f, fromScale = 0.97f, easing = Settle),
                side = spec.cardSide,
            ) {
                SkeletonText(time, colors)
                SkeletonField()
            }
            SkeletonStrip(
                Modifier
                    .padding(top = cardTop + 290.dp)
                    .enter(time, 0.60f, 0.74f, dy = 16f),
            )
            LandingRouter(
                hero = hero,
                spec = spec,
                statusBar = statusBar,
                alpha = { at(time(), Land, 0f to 0f, 0.22f to 1f) },
                progress = { at(time(), Land, 0.40f to 0f, 0.62f to 1f) },
                rise = { at(time(), Land, 0f to 40f, 0.22f to 0f) },
            )
        }
    }
}

// ------------------------------------------------------------------ E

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
                    val progress = at(time(), Settle, 0.28f to 0f, 0.44f to 1f)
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
                    scaleX = at(time(), Draw, 0f to 0f, 0.26f to 1f)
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
        SkeletonCard(
            top = 152.dp,
            height = 300.dp,
            paddingTop = 40.dp,
            modifier = Modifier.enter(time, 0.40f, 0.58f, dy = 30f, easing = Settle),
        ) {
            SvgIcon(BoardGlyphs.appMark(1.8f), 56.dp, p.accent, Modifier.enter(time, 0.50f, 0.64f, dy = 10f))
            Skeleton(time, colors, 190.dp, 16.dp, 8.dp, Modifier.padding(top = 14.dp))
            Skeleton(time, colors, 220.dp, 9.dp, 5.dp)
            SkeletonField()
        }
        SkeletonStrip(
            Modifier
                .padding(top = 472.dp)
                .enter(time, 0.52f, 0.68f, dy = 16f),
        )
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

/** F's two blobs, which swell in, the second 0.15 s behind. */
@Composable
private fun FormingBlobs(time: () -> Float, colors: SplashColors) {
    val profileA = remember { blurredDiskProfile(180f, 60f) }
    val profileB = remember { blurredDiskProfile(160f, 70f) }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                fun blob(t: Float, centerX: Float, centerY: Float, radius: Float, sigma: Float, color: Color, profile: FloatArray) {
                    val progress = at(t, Ease, 0f to 0f, 0.30f to 1f)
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

@Composable
private fun GlassBecomesCard(time: () -> Float, colors: SplashColors, modifier: Modifier) {
    val p = RouterPageTheme.palette
    BoxWithConstraints(modifier.background(p.bg).clipToBounds()) {
        val width = maxWidth
        FormingBlobs(time, colors)
        SkeletonBar(colors, Modifier.enter(time, 0.56f, 0.70f))
        GlassPane(time, colors, width, endWidth = width - 28.dp, startTop = 286.dp, endTop = 152.dp, contentTop = 93.dp)
        Column(
            Modifier
                .padding(top = 472.dp)
                .enter(time, 0.62f, 0.76f, dy = 8f),
        ) {
            SkeletonStrip(Modifier)
        }
    }
}

/**
 * F's opening (blobs, the glass pane, the name spreading in) and D's ending: the name fades, the
 * router lands on the start page's hero while the pane grows into the start card, and the bar and
 * strip skeletons fade in. D's keyframes run 4 % later here, so that its landing (40-62 %) is
 * exactly the pane's growth (44-66 %).
 */
@Composable
private fun GlassLandsRouter(time: () -> Float, colors: SplashColors, @DrawableRes hero: Int, modifier: Modifier) {
    val p = RouterPageTheme.palette
    BoxWithConstraints(modifier.background(p.bg).clipToBounds()) {
        val width = maxWidth
        val spec = startHeroSpec(maxWidth, maxHeight)
        val statusBar = statusBarHeight()
        val cardTop = statusBar + spec.cardTop
        FormingBlobs(time, colors)
        SkeletonBar(colors, Modifier.enter(time, 0.54f, 0.66f, dy = -8f), topInset = statusBar)
        GlassPane(
            time,
            colors,
            width,
            endWidth = minOf(width, spec.cardMaxWidth) - spec.cardSide * 2,
            startTop = statusBar + 286.dp,
            endTop = cardTop,
            contentTop = spec.cardPadTop,
        )
        SkeletonStrip(
            Modifier
                .padding(top = cardTop + 320.dp)
                .enter(time, 0.64f, 0.78f, dy = 16f),
        )
        LandingRouter(
            hero = hero,
            spec = spec,
            statusBar = statusBar,
            alpha = { at(time(), Land, 0.44f to 0f, 0.54f to 1f) },
            progress = { at(time(), Land, 0.44f to 0f, 0.66f to 1f) },
        )
    }
}

/** The pane that forms around the name, then grows into the start card. */
@Composable
private fun BoxScope.GlassPane(
    time: () -> Float,
    colors: SplashColors,
    width: Dp,
    endWidth: Dp,
    startTop: Dp,
    endTop: Dp,
    /** where the card's own skeleton starts, inside the pane */
    contentTop: Dp,
) {
    val p = RouterPageTheme.palette
    val t = time()
    val grow = at(t, Morph, 0.44f to 0f, 0.66f to 1f)
    val top = lerp(startTop.value, endTop.value, grow).dp
    // content-box sizes plus the 1 dp border
    val height = lerp(142f, 302f, grow).dp
    val paneWidth = lerp((width - 140.dp).value, endWidth.value, grow).dp
    val shape = RoundedCornerShape(lerp(36f, 28f, grow).dp)
    Box(
        modifier = Modifier
            .offset(y = top)
            .align(Alignment.TopCenter)
            .size(paneWidth, height)
            .graphicsLayer { alpha = at(time(), Morph, 0.08f to 0f, 0.26f to 1f) }
            .cssShadow(colors.shadow, blur = 60.dp, offsetY = 30.dp, shape = shape)
            .clip(shape)
            .background(p.glass)
            .border(1.dp, p.glassLine, shape),
        contentAlignment = Alignment.Center,
    ) {
        val spacing = at(t, Ease, 0.14f to 0.35f, 0.32f to -0.01f)
        Row(
            modifier = Modifier
                .wrapContentSize(unbounded = true)
                .graphicsLayer {
                    alpha = at(time(), Ease, 0.14f to 0f, 0.32f to 1f, 0.44f to 1f, 0.54f to 0f)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SvgIcon(BoardGlyphs.appMark(2.2f), 22.dp, p.accent)
            Text(
                stringResource(R.string.app_name),
                style = rpStyle(19f, ExtraBold, p.fg, tracking = spacing),
                maxLines = 1,
                softWrap = false,
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .wrapContentSize(Alignment.TopCenter, unbounded = true)
                .padding(top = contentTop)
                .width(266.dp)
                .enter(time, 0.62f, 0.76f, dy = 8f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SkeletonText(time, colors)
            SkeletonField()
        }
    }
}
