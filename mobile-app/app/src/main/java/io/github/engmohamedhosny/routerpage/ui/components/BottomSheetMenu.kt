package io.github.engmohamedhosny.routerpage.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.MidnightTheme
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.SkyTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeOption
import io.github.engmohamedhosny.routerpage.ui.theme.VioletTheme

/**
 * Bottom-sheet container styled with the desktop `dialog` menu surface, 1dp `glassLine` border,
 * top drag handle, and optional muted header (e.g. "Home router · 192.168.1.250").
 */
@Composable
fun BottomSheetMenuContainer(
    modifier: Modifier = Modifier,
    header: String? = null,
    showHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = RouterPageTheme.palette
    val shape = RouterPageTheme.shapes.bottomSheet

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 16.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.cardShadow,
                spotColor = palette.cardShadow,
            )
            .clip(shape)
            .background(palette.dialog)
            .border(1.dp, palette.glassLine, shape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        if (showHandle) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 2.dp, bottom = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(palette.divider),
            )
        }
        if (!header.isNullOrBlank()) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                ),
                color = palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
            )
        }
        content()
    }
}

/**
 * Single action row inside a bottom-sheet menu (⋮ menu or router ⋯ sheet), matching desktop `.mi`
 * items with Android ≥ 48dp touch height.
 */
@Composable
fun BottomSheetMenuItem(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val palette = RouterPageTheme.palette
    val itemColor = if (destructive) palette.bad else palette.fg
    val iconColor = if (destructive) palette.bad else palette.fg.copy(alpha = 0.80f)
    val shape = RouterPageTheme.shapes.menuItem

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = itemColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * 1dp separator between menu groups inside a bottom sheet.
 */
@Composable
fun BottomSheetMenuDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        thickness = 1.dp,
        color = RouterPageTheme.palette.divider,
    )
}

/**
 * Theme swatch row from the desktop ⋮ menu (`design-brief.md` §Style & `Flow.dc.html` lines 280–289):
 * Graphite (`sky`), Midnight (`midnight`), Violet (`violet`).
 */
@Composable
fun BottomSheetThemeRow(
    selected: ThemeOption,
    onSelect: (ThemeOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painter = painterResource(RpIcons.Palette),
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.rp_theme_label),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.fg,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemeSwatchTile(
                label = stringResource(R.string.rp_theme_graphite),
                primary = SkyTheme.light.accent,
                darkBg = SkyTheme.dark.bg,
                selected = selected == ThemeOption.Sky,
                onClick = { onSelect(ThemeOption.Sky) },
                modifier = Modifier.weight(1f),
            )
            ThemeSwatchTile(
                label = stringResource(R.string.rp_theme_midnight),
                primary = MidnightTheme.light.accent,
                darkBg = MidnightTheme.dark.bg,
                selected = selected == ThemeOption.Midnight,
                onClick = { onSelect(ThemeOption.Midnight) },
                modifier = Modifier.weight(1f),
            )
            ThemeSwatchTile(
                label = stringResource(R.string.rp_theme_violet),
                primary = VioletTheme.light.accent,
                darkBg = VioletTheme.dark.bg,
                selected = selected == ThemeOption.Violet,
                onClick = { onSelect(ThemeOption.Violet) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ThemeSwatchTile(
    label: String,
    primary: Color,
    darkBg: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 56.dp)
            .semantics { this.selected = selected }
            .clip(shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.accent else palette.divider,
                shape = shape,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(modifier = Modifier.width(26.dp).height(18.dp)) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.CenterStart)
                    .clip(CircleShape)
                    .background(primary)
                    .border(2.dp, palette.dialog, CircleShape),
            )
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = 10.dp)
                    .clip(CircleShape)
                    .background(darkBg)
                    .border(2.dp, palette.dialog, CircleShape),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                letterSpacing = 0.sp,
            ),
            color = palette.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BottomSheetMenuPreviewContent(
    header: String = "Home router · 192.168.1.250",
    openLabel: String = "My routers",
    checkLabel: String = "Check connection",
    editLabel: String = "Edit…",
    removeLabel: String = "Remove",
) {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 16.dp, start = 12.dp, end = 12.dp)) {
        BottomSheetMenuContainer(header = header) {
            BottomSheetMenuItem(icon = RpIcons.Router, label = openLabel, onClick = {})
            BottomSheetMenuItem(icon = RpIcons.Pulse, label = checkLabel, onClick = {})
            BottomSheetMenuItem(icon = RpIcons.Edit, label = editLabel, onClick = {})
            BottomSheetMenuDivider()
            BottomSheetThemeRow(selected = ThemeOption.Sky, onSelect = {})
            BottomSheetMenuDivider()
            BottomSheetMenuItem(
                icon = RpIcons.Trash,
                label = removeLabel,
                destructive = true,
                onClick = {},
            )
        }
    }
}

@Preview(name = "BottomSheetMenu Light", widthDp = 360, showBackground = true)
@Composable
private fun BottomSheetMenuLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        BottomSheetMenuPreviewContent()
    }
}

@Preview(name = "BottomSheetMenu Dark", widthDp = 360, showBackground = true)
@Composable
private fun BottomSheetMenuDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        BottomSheetMenuPreviewContent()
    }
}

@Preview(name = "BottomSheetMenu RTL", widthDp = 360, showBackground = true)
@Composable
private fun BottomSheetMenuRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            BottomSheetMenuPreviewContent(
                header = "راوتر المنزل · 192.168.1.250",
                openLabel = "الراوترات المحفوظة",
                checkLabel = "فحص الاتصال",
                editLabel = "تعديل…",
                removeLabel = "حذف",
            )
        }
    }
}
