package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * 2dp loading line placed along the bottom edge of the top bar (never inside the address pill),
 * painted in `accent` with a soft glow while loading and switching to `bad` on error.
 *
 * The canvas height is 6dp so the 2dp crisp line sits at the top and its 4dp soft glow fades out
 * cleanly beneath it without clipping. RTL-safe: fills from start to end.
 */
@Composable
fun LoadingLine(
    progress: Float,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    visible: Boolean = true,
) {
    val palette = RouterPageTheme.palette
    val clamped = if (isError) 1f else progress.coerceIn(0f, 1f)
    val lineColor = if (isError) palette.bad else palette.accent
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp),
    ) {
        if (!visible || clamped <= 0f) return@Canvas

        val lineHeightPx = 2.dp.toPx()
        val glowHeightPx = (size.height - lineHeightPx).coerceAtLeast(0f)
        val fillWidth = size.width * clamped
        val startX = if (isRtl) size.width - fillWidth else 0f

        // Soft glow under the 2dp line.
        if (glowHeightPx > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        lineColor.copy(alpha = 0.36f),
                        lineColor.copy(alpha = 0.10f),
                        Color.Transparent,
                    ),
                    startY = lineHeightPx,
                    endY = size.height,
                ),
                topLeft = Offset(startX, lineHeightPx),
                size = Size(fillWidth, glowHeightPx),
            )
        }

        // Crisp 2dp progress bar.
        drawRect(
            color = lineColor,
            topLeft = Offset(startX, 0f),
            size = Size(fillWidth, lineHeightPx),
        )

        // Subtle feathered leading edge while actively loading (no round dot).
        if (!isError && clamped in 0.02f..0.98f) {
            val featherW = 6.dp.toPx()
            val edgeStart = if (isRtl) (startX - featherW).coerceAtLeast(0f) else startX + fillWidth
            val edgeWidth = if (isRtl) startX - edgeStart else (size.width - edgeStart).coerceAtMost(featherW)
            if (edgeWidth > 0f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = if (isRtl) {
                            listOf(Color.Transparent, lineColor.copy(alpha = 0.45f))
                        } else {
                            listOf(lineColor.copy(alpha = 0.45f), Color.Transparent)
                        },
                        startX = edgeStart,
                        endX = edgeStart + edgeWidth,
                    ),
                    topLeft = Offset(edgeStart, 0f),
                    size = Size(edgeWidth, lineHeightPx),
                )
            }
        }
    }
}

@Preview(name = "LoadingLine Light", widthDp = 360, showBackground = true)
@Composable
private fun LoadingLineLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LoadingLine(progress = 0.62f)
                LoadingLine(progress = 1f, isError = true)
            }
        }
    }
}

@Preview(name = "LoadingLine Dark", widthDp = 360, showBackground = true)
@Composable
private fun LoadingLineDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LoadingLine(progress = 0.62f)
                LoadingLine(progress = 1f, isError = true)
            }
        }
    }
}

@Preview(name = "LoadingLine RTL", widthDp = 360, showBackground = true)
@Composable
private fun LoadingLineRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    LoadingLine(progress = 0.62f)
                    LoadingLine(progress = 1f, isError = true)
                }
            }
        }
    }
}
