package io.github.engmohamedhosny.routerpage.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Frosted glass card/panel surface matching the desktop `.glass` recipe:
 * - Semi-transparent `glass` fill + 1dp `glassLine` border.
 * - On API 31+ (when not a low-RAM device), applies a `RenderEffect` (`BlurEffect`) on an
 *   oversized frosted backing layer clipped to [shape], keeping foreground text/icons sharp and
 *   avoiding any dark inset vignette along card edges.
 * - Below API 31, or when `ActivityManager.isLowRamDevice` is true, falls back to the solid
 *   `dialog` surface colour with a subtle elevation shadow and no blur pass.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RouterPageTheme.shapes.tile,
    borderColor: Color = RouterPageTheme.palette.glassLine,
    borderWidth: Dp = 1.dp,
    blurRadius: Dp = 24.dp,
    shadowElevation: Dp = 10.dp,
    forceSolidFallback: Boolean? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = RouterPageTheme.palette
    val useSolidFallback = forceSolidFallback
        ?: (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || RouterPageTheme.isLowRam)
    val fillColor = if (useSolidFallback) palette.dialog else palette.glass
    val blurPx = with(LocalDensity.current) { blurRadius.toPx() }

    Box(
        modifier = modifier
            .then(
                // Android's Modifier.shadow draws a dark box behind the entire bounds, which bleeds
                // through semi-transparent dark glass (5% alpha). Apply native shadow only on the
                // opaque solid fallback; frosted glass relies on its crisp glassLine + ambient glow.
                if (useSolidFallback && shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation / 2,
                        shape = shape,
                        clip = false,
                        ambientColor = palette.cardShadow,
                        spotColor = palette.cardShadow,
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape),
    ) {
        if (useSolidFallback) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(fillColor),
            )
        } else {
            // Frosted backing layer: draw oversized beyond the blur kernel before applying
            // RenderEffect so TileMode.Clamp never vignettes transparent outside pixels inward.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0f) {
                            Modifier.graphicsLayer {
                                renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
                                clip = false
                            }
                        } else {
                            Modifier
                        },
                    )
                    .drawBehind {
                        val bleed = blurPx.coerceAtLeast(0f)
                        drawRect(
                            color = fillColor,
                            topLeft = Offset(-bleed, -bleed),
                            size = Size(size.width + bleed * 2f, size.height + bleed * 2f),
                        )
                    },
            )
        }

        // Crisp 1dp glassLine border above the backing layer.
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(width = borderWidth, color = borderColor, shape = shape),
        )

        CompositionLocalProvider(LocalContentColor provides palette.fg) {
            content()
        }
    }
}

@Preview(name = "GlassSurface Light", widthDp = 360, showBackground = true)
@Composable
private fun GlassSurfaceLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RouterPageTheme.shapes.mainCard,
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Let's open your router", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Built for old ISP routers that newer browsers block.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RouterPageTheme.palette.muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Preview(name = "GlassSurface Dark", widthDp = 360, showBackground = true)
@Composable
private fun GlassSurfaceDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RouterPageTheme.shapes.mainCard,
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Let's open your router", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Built for old ISP routers that newer browsers block.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RouterPageTheme.palette.muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Preview(name = "GlassSurface RTL Solid Fallback", widthDp = 360, showBackground = true)
@Composable
private fun GlassSurfaceRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = true) {
            GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RouterPageTheme.shapes.mainCard,
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text("لنفتح صفحة الراوتر", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "وضع الأجهزة منخفضة الذاكرة بخلفية صلبة.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = RouterPageTheme.palette.muted,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
