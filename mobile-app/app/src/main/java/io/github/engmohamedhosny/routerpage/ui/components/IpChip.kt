package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Quick-pick router IP chip shown below the Start page address field (`Final.dc.html` & `ui.css`).
 *
 * - Visual height 36dp, 10dp radius, `chip` background (or `dialog` on low-RAM), 1dp `glassLine`
 *   border, tabular numerals, LTR text direction so IPv4 stays intact in RTL locales.
 * - Wrapped in a 48dp minimum touch target for Android accessibility.
 * - Displays the accent clock icon when [isRecent] is true ("Opened before").
 */
@Composable
fun IpChip(
    ip: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isRecent: Boolean = false,
) {
    val palette = RouterPageTheme.palette
    val shape = RouterPageTheme.shapes.chip
    val fill = if (RouterPageTheme.isLowRam) palette.dialog else palette.chip

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(shape)
                .background(fill)
                .border(1.dp, palette.glassLine, shape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isRecent) {
                Icon(
                    painter = painterResource(RpIcons.Clock),
                    contentDescription = stringResource(R.string.rp_chip_opened_before),
                    tint = palette.accent,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = ip,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                    textDirection = TextDirection.Ltr,
                ),
                color = palette.fg,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IpChipPreviewContent() {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            IpChip(ip = "192.168.1.250", isRecent = true, onClick = {})
            IpChip(ip = "192.168.1.1", isRecent = true, onClick = {})
            IpChip(ip = "192.168.0.1", isRecent = false, onClick = {})
            IpChip(ip = "192.168.1.254", isRecent = false, onClick = {})
            IpChip(ip = "10.0.0.1", isRecent = false, onClick = {})
        }
    }
}

@Preview(name = "IpChip Light", widthDp = 360, showBackground = true)
@Composable
private fun IpChipLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) { IpChipPreviewContent() }
}

@Preview(name = "IpChip Dark", widthDp = 360, showBackground = true)
@Composable
private fun IpChipDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) { IpChipPreviewContent() }
}

@Preview(name = "IpChip RTL", widthDp = 360, showBackground = true)
@Composable
private fun IpChipRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) { IpChipPreviewContent() }
    }
}
