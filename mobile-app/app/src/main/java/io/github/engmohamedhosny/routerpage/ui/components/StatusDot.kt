package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Reachability state for a saved router (`HANDOFF.md` §7 & `Routers.dc.html`).
 */
enum class RouterStatus {
    Online,
    Offline,
    Checking,
}

/**
 * Status dot + optional label ("Online" in `ok`, "Offline" in `off`, "Checking…" in `muted`).
 */
@Composable
fun StatusDot(
    status: RouterStatus,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    dotSize: Dp = 7.dp,
) {
    val palette = RouterPageTheme.palette
    val color = when (status) {
        RouterStatus.Online -> palette.ok
        RouterStatus.Offline -> palette.off
        RouterStatus.Checking -> palette.muted
    }
    val label = when (status) {
        RouterStatus.Online -> stringResource(R.string.rp_status_online)
        RouterStatus.Offline -> stringResource(R.string.rp_status_offline)
        RouterStatus.Checking -> stringResource(R.string.rp_status_checking)
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(color),
        )
        if (showLabel) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                ),
                color = color,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StatusDotPreviewContent() {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            StatusDot(RouterStatus.Online)
            StatusDot(RouterStatus.Offline)
            StatusDot(RouterStatus.Checking)
        }
    }
}

@Preview(name = "StatusDot Light", widthDp = 360, showBackground = true)
@Composable
private fun StatusDotLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) { StatusDotPreviewContent() }
}

@Preview(name = "StatusDot Dark", widthDp = 360, showBackground = true)
@Composable
private fun StatusDotDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) { StatusDotPreviewContent() }
}

@Preview(name = "StatusDot RTL", widthDp = 360, showBackground = true)
@Composable
private fun StatusDotRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) { StatusDotPreviewContent() }
    }
}
