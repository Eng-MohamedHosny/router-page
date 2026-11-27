package io.github.engmohamedhosny.routerpage.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Accent primary action button matching desktop `.btn-primary` (radius 13dp, `accent` fill,
 * `onAccent` foreground, 15sp Bold, ≥ 48dp touch height).
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes leadingIcon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
) {
    val palette = RouterPageTheme.palette
    val shape = RouterPageTheme.shapes.button

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(palette.accent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (leadingIcon != null) {
            Icon(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                tint = palette.onAccent,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = palette.onAccent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) {
            Icon(
                painter = painterResource(trailingIcon),
                contentDescription = null,
                tint = palette.onAccent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Secondary frosted button matching desktop `.btn-secondary` (radius 13dp, `chip` fill or
 * transparent when [ghost] is true, 1dp `glassLine` border, `fg` text, 14.5sp Bold/SemiBold,
 * ≥ 48dp touch height).
 */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ghost: Boolean = false,
    @DrawableRes leadingIcon: Int? = null,
) {
    val palette = RouterPageTheme.palette
    val shape = RouterPageTheme.shapes.button
    val fill = when {
        ghost -> Color.Transparent
        RouterPageTheme.isLowRam -> palette.dialog
        else -> palette.chip
    }

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(fill)
            .border(1.dp, palette.glassLine, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (leadingIcon != null) {
            Icon(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                tint = palette.fg,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.5.sp,
                fontWeight = if (ghost) FontWeight.SemiBold else FontWeight.Bold,
            ),
            color = palette.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Soft-red destructive action button matching desktop `.btn-danger` (`badSoft` fill, `bad` text).
 */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = RouterPageTheme.palette
    val shape = RouterPageTheme.shapes.button

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(palette.badSoft)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = palette.bad,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ButtonsPreviewContent(
    primary: String = "Open",
    secondary: String = "Edit router",
    danger: String = "Remove",
) {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(
                text = primary,
                trailingIcon = RpIcons.ArrowForward,
                onClick = {},
            )
            SecondaryButton(
                text = secondary,
                onClick = {},
            )
            DangerButton(
                text = danger,
                onClick = {},
            )
        }
    }
}

@Preview(name = "Buttons Light", widthDp = 360, showBackground = true)
@Composable
private fun ButtonsLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) { ButtonsPreviewContent() }
}

@Preview(name = "Buttons Dark", widthDp = 360, showBackground = true)
@Composable
private fun ButtonsDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) { ButtonsPreviewContent() }
}

@Preview(name = "Buttons RTL", widthDp = 360, showBackground = true)
@Composable
private fun ButtonsRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            ButtonsPreviewContent(primary = "فتح", secondary = "تعديل", danger = "حذف")
        }
    }
}
