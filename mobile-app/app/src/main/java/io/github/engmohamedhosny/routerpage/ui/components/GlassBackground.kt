package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Full-bleed soft canvas background with the two large blurred ambient blobs (`blobA` and `blobB`),
 * mirroring the final desktop boards (`bg` + `.blobA` + `.blobB`).
 *
 * Uses smooth multi-stop radial gradients instead of offscreen GPU blur passes so the ambient glow
 * renders identically across API 24–36 with minimal RAM overhead. On low-RAM devices
 * (`ActivityManager.isLowRamDevice`), blobs are omitted to match desktop's low-resource mode.
 *
 * RTL-safe: `blobA` anchors to the inline-start edge and `blobB` anchors to the inline-end edge.
 */
@Composable
fun GlassBackground(
    modifier: Modifier = Modifier,
    showBlobs: Boolean = !RouterPageTheme.isLowRam,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = RouterPageTheme.palette
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Box(
        modifier = modifier
            .background(palette.bg),
    ) {
        if (showBlobs) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val minSide = minOf(w, h).coerceAtLeast(1f)

                // blobA: start-side mid-lower glow (desktop: 620px circle at start -160px, top 220px)
                val radiusA = (minSide * 0.92f).coerceAtLeast(220.dp.toPx())
                val centerA = Offset(
                    x = if (isRtl) w + w * 0.14f else -w * 0.14f,
                    y = h * 0.42f,
                )
                drawCircle(
                    brush = softBlobBrush(palette.blobA, centerA, radiusA),
                    radius = radiusA,
                    center = centerA,
                )

                // blobB: end-side upper glow (desktop: 560px circle at end -120px, top -140px)
                val radiusB = (minSide * 0.85f).coerceAtLeast(200.dp.toPx())
                val centerB = Offset(
                    x = if (isRtl) -w * 0.10f else w + w * 0.10f,
                    y = h * 0.04f,
                )
                drawCircle(
                    brush = softBlobBrush(palette.blobB, centerB, radiusB),
                    radius = radiusB,
                    center = centerB,
                )
            }
        }
        Box(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

private fun softBlobBrush(color: Color, center: Offset, radius: Float): Brush {
    val baseAlpha = color.alpha
    return Brush.radialGradient(
        colorStops = arrayOf(
            0.0f to color,
            0.35f to color.copy(alpha = baseAlpha * 0.78f),
            0.65f to color.copy(alpha = baseAlpha * 0.32f),
            0.88f to color.copy(alpha = baseAlpha * 0.08f),
            1.0f to Color.Transparent,
        ),
        center = center,
        radius = radius,
    )
}

@Preview(name = "GlassBackground Light", widthDp = 360, heightDp = 240, showBackground = true)
@Composable
private fun GlassBackgroundLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxSize()) {
            Text(
                text = "Sky light canvas",
                color = RouterPageTheme.palette.fg,
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
            )
        }
    }
}

@Preview(name = "GlassBackground Dark", widthDp = 360, heightDp = 240, showBackground = true)
@Composable
private fun GlassBackgroundDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxSize()) {
            Text(
                text = "Graphite dark canvas",
                color = RouterPageTheme.palette.fg,
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
            )
        }
    }
}

@Preview(name = "GlassBackground RTL", widthDp = 360, heightDp = 240, showBackground = true)
@Composable
private fun GlassBackgroundRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            GlassBackground(Modifier.fillMaxSize()) {
                Text(
                    text = "خلفية زجاجية",
                    color = RouterPageTheme.palette.fg,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp),
                )
            }
        }
    }
}
