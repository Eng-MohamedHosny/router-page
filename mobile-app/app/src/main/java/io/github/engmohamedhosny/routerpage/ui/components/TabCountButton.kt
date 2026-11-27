package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
 * Chrome-for-Android-style tab-count button (`design-brief.md` §Tabs on mobile):
 * a 22dp rounded square with a 2dp stroke matching the app's 2px-stroke icon set, displaying the
 * current open tab count centered inside, wrapped in a 48dp touch target.
 */
@Composable
fun TabCountButton(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    val palette = RouterPageTheme.palette
    val safeCount = count.coerceAtLeast(0)
    val label = if (safeCount > 99) "99+" else safeCount.toString()
    val cd = stringResource(R.string.rp_tabs_count_cd, safeCount)
    val strokeColor = if (active) palette.accent else palette.fg
    val fillColor = if (active) palette.soft else Color.Transparent

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics { contentDescription = cd }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RouterPageTheme.shapes.tabCount)
                .background(fillColor)
                .border(2.dp, strokeColor, RouterPageTheme.shapes.tabCount),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (safeCount > 99) 8.5.sp else 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.sp,
                    fontFeatureSettings = "tnum",
                    textDirection = TextDirection.Ltr,
                ),
                color = strokeColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TabCountButtonPreviewContent() {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TabCountButton(count = 1, onClick = {})
            TabCountButton(count = 4, active = true, onClick = {})
            TabCountButton(count = 12, onClick = {})
        }
    }
}

@Preview(name = "TabCountButton Light", widthDp = 360, showBackground = true)
@Composable
private fun TabCountButtonLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        TabCountButtonPreviewContent()
    }
}

@Preview(name = "TabCountButton Dark", widthDp = 360, showBackground = true)
@Composable
private fun TabCountButtonDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        TabCountButtonPreviewContent()
    }
}

@Preview(name = "TabCountButton RTL", widthDp = 360, showBackground = true)
@Composable
private fun TabCountButtonRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            TabCountButtonPreviewContent()
        }
    }
}
