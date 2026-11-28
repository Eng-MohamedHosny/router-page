package io.github.engmohamedhosny.routerpage.ui.screens.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import io.github.engmohamedhosny.routerpage.ui.components.RpIcons
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardRouterTopBar
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSecondaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.MockRouterPageBackdrop
import io.github.engmohamedhosny.routerpage.ui.screens.common.TopBarBadge
import io.github.engmohamedhosny.routerpage.ui.screens.common.rememberBoardColors
import io.github.engmohamedhosny.routerpage.ui.screens.common.sheetTopBorder
import io.github.engmohamedhosny.routerpage.ui.theme.MidnightTheme
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.SkyTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeOption
import io.github.engmohamedhosny.routerpage.ui.theme.VioletTheme

// --------------------------------------------------------------------------- ⋮ Menu Sheet

enum class BrowserMenuAction {
    NewTab,
    MyRouters,
    AddRouter,
    FindOnPage,
    SecurityForOldRouters,
    SavedSignIns,
    ClearBrowsingData,
    Settings,
    HelpAndFeedback,
    AboutRouterPage,
}

@Immutable
data class BrowserMenuSheetState(
    val zoomPercent: Int = 100,
    val selectedTheme: ThemeOption = ThemeOption.Sky,
)

/**
 * ⋮ menu bottom sheet matching `docs/mobile/design-handoff/project/Sheets.dc.html` (screen A) 1:1.
 */
@Composable
fun BrowserMenuSheet(
    state: BrowserMenuSheetState,
    onAction: (BrowserMenuAction) -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onSelectTheme: (ThemeOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val colors = rememberBoardColors()
    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val menuCd = stringResource(R.string.rp_b_sheets_menu_cd)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = menuCd }
            .shadow(
                elevation = 20.dp,
                shape = sheetShape,
                clip = false,
                ambientColor = Color(0x400A081E),
                spotColor = Color(0x400A081E),
            )
            .clip(sheetShape)
            .background(palette.dialog)
            .sheetTopBorder(cornerRadius = 24.dp, strokeWidth = 1.dp, color = palette.glassLine)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
    ) {
        // Drag handle: 36×4dp, radius 2dp, track color, margin-bottom 6dp
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 6.dp)
                .size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.track),
        )

        // 3 quick action tiles (gap: 6dp, padding: 4dp 4dp 8dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuickActionTile(
                icon = BoardIcons.Plus20,
                label = stringResource(R.string.rp_b_sheets_new_tab),
                onClick = { onAction(BrowserMenuAction.NewTab) },
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                icon = ImageVector.vectorResource(RpIcons.Router),
                label = stringResource(R.string.rp_b_sheets_my_routers),
                onClick = { onAction(BrowserMenuAction.MyRouters) },
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                icon = ImageVector.vectorResource(RpIcons.RouterAdd),
                label = stringResource(R.string.rp_b_sheets_add_router),
                onClick = { onAction(BrowserMenuAction.AddRouter) },
                modifier = Modifier.weight(1f),
            )
        }

        // Zoom row (height: 46dp, padding: 0 12dp, gap: 14dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = BoardIcons.Search,
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.rp_b_sheets_zoom),
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.5.sp,
                    color = palette.fg,
                ),
                modifier = Modifier.weight(1f),
            )
            val stepperShape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .clip(stepperShape)
                    .border(1.dp, palette.divider, stepperShape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val zoomOutCd = stringResource(R.string.rp_b_sheets_zoom_out_cd)
                val zoomInCd = stringResource(R.string.rp_b_sheets_zoom_in_cd)
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 38.dp)
                        .semantics { contentDescription = zoomOutCd }
                        .clickable(role = Role.Button, onClick = onZoomOut),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "−",
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 18.sp,
                            color = palette.fg,
                        ),
                    )
                }
                Text(
                    text = "${state.zoomPercent}%",
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = palette.fg,
                        textAlign = TextAlign.Center,
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.width(52.dp),
                )
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 38.dp)
                        .semantics { contentDescription = zoomInCd }
                        .clickable(role = Role.Button, onClick = onZoomIn),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+",
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 18.sp,
                            color = palette.fg,
                        ),
                    )
                }
            }
        }

        // Theme row (padding: 4dp 12dp 8dp, gap: 8dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = BoardIcons.Palette,
                    contentDescription = null,
                    tint = palette.muted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.rp_b_sheets_theme),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.5.sp,
                        color = palette.fg,
                    ),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MenuThemeTile(
                    label = stringResource(R.string.rp_theme_graphite),
                    c1 = SkyTheme.light.accent,
                    c2 = SkyTheme.dark.bg,
                    borderRingColor = colors.dialogSolid,
                    selected = state.selectedTheme == ThemeOption.Sky,
                    onClick = { onSelectTheme(ThemeOption.Sky) },
                    modifier = Modifier.weight(1f),
                )
                MenuThemeTile(
                    label = stringResource(R.string.rp_theme_midnight),
                    c1 = MidnightTheme.light.accent,
                    c2 = MidnightTheme.dark.bg,
                    borderRingColor = colors.dialogSolid,
                    selected = state.selectedTheme == ThemeOption.Midnight,
                    onClick = { onSelectTheme(ThemeOption.Midnight) },
                    modifier = Modifier.weight(1f),
                )
                MenuThemeTile(
                    label = stringResource(R.string.rp_theme_violet),
                    c1 = VioletTheme.light.accent,
                    c2 = VioletTheme.dark.bg,
                    borderRingColor = colors.dialogSolid,
                    selected = state.selectedTheme == ThemeOption.Violet,
                    onClick = { onSelectTheme(ThemeOption.Violet) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Menu items list (with exact dividers before index 1 and 4)
        MenuActionRow(
            icon = BoardIcons.Search,
            label = stringResource(R.string.rp_b_sheets_find),
            onClick = { onAction(BrowserMenuAction.FindOnPage) },
        )
        MenuDividerLine()
        MenuActionRow(
            icon = BoardIcons.Shield20,
            label = stringResource(R.string.rp_b_sheets_security),
            onClick = { onAction(BrowserMenuAction.SecurityForOldRouters) },
        )
        MenuActionRow(
            icon = BoardIcons.Key,
            label = stringResource(R.string.rp_b_sheets_saved_signins),
            onClick = { onAction(BrowserMenuAction.SavedSignIns) },
        )
        MenuActionRow(
            icon = BoardIcons.Trash,
            label = stringResource(R.string.rp_b_sheets_clear_data),
            onClick = { onAction(BrowserMenuAction.ClearBrowsingData) },
        )
        MenuDividerLine()
        MenuActionRow(
            icon = BoardIcons.Gear20,
            label = stringResource(R.string.rp_b_sheets_settings),
            onClick = { onAction(BrowserMenuAction.Settings) },
        )
        MenuActionRow(
            icon = BoardIcons.Help,
            label = stringResource(R.string.rp_b_sheets_help),
            onClick = { onAction(BrowserMenuAction.HelpAndFeedback) },
        )
        MenuActionRow(
            icon = BoardIcons.Info,
            label = stringResource(R.string.rp_b_sheets_about),
            onClick = { onAction(BrowserMenuAction.AboutRouterPage) },
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberBoardColors()
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier
            .height(68.dp)
            .clip(shape)
            .background(colors.quickBg)
            .then(
                if (colors.quickBorder != null) {
                    Modifier.border(1.dp, colors.quickBorder, shape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.quickIcon,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = colors.quickFg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MenuThemeTile(
    label: String,
    c1: Color,
    c2: Color,
    borderRingColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .height(54.dp)
            .semantics { this.selected = selected }
            .clip(shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.accent else palette.divider,
                shape = shape,
            )
            .clickable(role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Box(modifier = Modifier.size(width = 26.dp, height = 16.dp)) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.CenterStart)
                    .clip(CircleShape)
                    .background(borderRingColor)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(c1),
            )
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = 10.dp)
                    .clip(CircleShape)
                    .background(borderRingColor)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(c2),
            )
        }
        Text(
            text = label,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = 11.5.sp,
                color = palette.fg,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val palette = RouterPageTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.fg,
            modifier = Modifier
                .size(18.dp)
                .alpha(0.8f),
        )
        Text(
            text = label,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Medium,
                fontSize = 14.5.sp,
                color = palette.fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MenuDividerLine() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
        thickness = 1.dp,
        color = RouterPageTheme.palette.divider,
    )
}

// --------------------------------------------------------------------------- Diagnostics Sheet

enum class DiagnosticsValueTone {
    Normal,
    Warn,
    Ok,
    Bad,
}

@Immutable
data class DiagnosticsRow(
    val label: String,
    val value: String,
    val tone: DiagnosticsValueTone = DiagnosticsValueTone.Normal,
)

@Immutable
data class DiagnosticsSheetState(
    val subtitle: String = "192.168.1.250 · HG531 V1",
    val rows: List<DiagnosticsRow> = DefaultRows,
) {
    companion object {
        val DefaultRows = listOf(
            DiagnosticsRow("TLS version", "TLS 1.0 (legacy)", DiagnosticsValueTone.Warn),
            DiagnosticsRow("Cipher", "TLS_RSA_WITH_AES_128_CBC_SHA"),
            DiagnosticsRow("Certificate", "Self-signed · expired 2019", DiagnosticsValueTone.Warn),
            DiagnosticsRow("Shims", "cert-bypass · tls-legacy"),
            DiagnosticsRow("Ladder rung", "3 of 5"),
            DiagnosticsRow("Network", "Wi-Fi “Home-5G”"),
            DiagnosticsRow("Gateway", "192.168.1.1 · answers", DiagnosticsValueTone.Ok),
        )
    }
}

/**
 * Connection diagnostics bottom sheet matching `docs/mobile/design-handoff/project/Sheets.dc.html`
 * (screen B) 1:1.
 */
@Composable
fun DiagnosticsSheet(
    state: DiagnosticsSheetState,
    onCopyDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val title = stringResource(R.string.rp_b_diag_title)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = title }
            .shadow(
                elevation = 20.dp,
                shape = sheetShape,
                clip = false,
                ambientColor = Color(0x400A081E),
                spotColor = Color(0x400A081E),
            )
            .clip(sheetShape)
            .background(palette.dialog)
            .sheetTopBorder(cornerRadius = 24.dp, strokeWidth = 1.dp, color = palette.glassLine)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Drag handle: 36×4dp, radius 2dp
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.track),
        )

        // Header row (gap: 12dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.okSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BoardIcons.Pulse,
                    contentDescription = null,
                    tint = palette.ok,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column {
                Text(
                    text = title,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        color = palette.fg,
                    ),
                )
                Text(
                    text = state.subtitle,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = palette.muted,
                        textDirection = TextDirection.Ltr,
                    ),
                )
            }
        }

        // Key-value card (radius: 16dp, padding: 2dp 14dp)
        val cardShape = RoundedCornerShape(16.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(palette.chip)
                .border(1.dp, palette.glassLine, cardShape)
                .padding(horizontal = 14.dp, vertical = 2.dp),
        ) {
            state.rows.forEachIndexed { idx, row ->
                if (idx > 0) {
                    HorizontalDivider(thickness = 1.dp, color = palette.divider)
                }
                val valColor = when (row.tone) {
                    DiagnosticsValueTone.Normal -> palette.fg
                    DiagnosticsValueTone.Warn -> palette.warn
                    DiagnosticsValueTone.Ok -> palette.ok
                    DiagnosticsValueTone.Bad -> palette.bad
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = row.label,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 13.sp,
                            color = palette.muted,
                        ),
                    )
                    Text(
                        text = row.value,
                        // all the room the label leaves, so a long value wraps instead of squeezing it
                        modifier = Modifier.weight(1f),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = valColor,
                            textAlign = TextAlign.End,
                            textDirection = TextDirection.Ltr,
                        ),
                    )
                }
            }
        }

        // Copy diagnostics button (height: 48dp, radius: 14dp)
        BoardSecondaryButton(
            text = stringResource(R.string.rp_b_diag_copy),
            onClick = onCopyDiagnostics,
            modifier = Modifier.fillMaxWidth(),
            height = 48.dp,
            cornerRadius = 14.dp,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold,
            leadingIcon = BoardIcons.Copy,
            leadingIconSize = 16.dp,
        )
    }
}

// --------------------------------------------------------------------------- Find On Page Bar

@Immutable
data class FindOnPageBarState(
    val query: String = "wlan",
    val activeMatchIndex: Int = 1,
    val totalMatches: Int = 4,
)

/**
 * Find-on-page top bar matching `docs/mobile/design-handoff/project/Sheets.dc.html` (screen C) 1:1.
 */
@Composable
fun FindOnPageBar(
    state: FindOnPageBarState,
    onQueryChange: (String) -> Unit,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Take the keyboard as soon as the bar opens. */
    autoFocus: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(autoFocus) { if (autoFocus) focus.requestFocus() }
    val palette = RouterPageTheme.palette
    val fieldShape = RoundedCornerShape(12.dp)
    val findCd = stringResource(R.string.rp_b_find_label)
    val countText = stringResource(R.string.rp_b_find_count, state.activeMatchIndex, state.totalMatches)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                clip = false,
                ambientColor = Color(0x1F0A1428),
                spotColor = Color(0x1F0A1428),
            )
            .background(palette.dialog),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Search input container (height: 40dp, radius: 12dp, 2dp accent border)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(fieldShape)
                    .background(palette.field)
                    .border(2.dp, palette.accent, fieldShape)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = BoardIcons.Search,
                    contentDescription = null,
                    tint = palette.muted,
                    modifier = Modifier.size(16.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = state.query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = palette.fg,
                            textDirection = TextDirection.Ltr,
                        ),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focus)
                            .semantics { contentDescription = findCd },
                    )
                }
                Text(
                    text = countText,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = palette.muted,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }

            // Up (prev), Down (next), Close buttons: 44×44dp each
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onPreviousMatch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BoardIcons.ChevronUp,
                    contentDescription = stringResource(R.string.rp_b_find_prev_cd),
                    tint = palette.fg,
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onNextMatch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BoardIcons.ChevronDown,
                    contentDescription = stringResource(R.string.rp_b_find_next_cd),
                    tint = palette.fg,
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BoardIcons.Close24,
                    contentDescription = stringResource(R.string.rp_b_close),
                    tint = palette.muted,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.glassLine)
    }
}

// --------------------------------------------------------------------------- Previews

@Preview(name = "Browser Menu Sheet Light", widthDp = 360, heightDp = 800)
@Composable
private fun BrowserMenuSheetLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            Column(modifier = Modifier.fillMaxSize()) {
                BoardRouterTopBar(
                    address = "192.168.1.250",
                    badge = TopBarBadge.LegacyTls(),
                    tabCount = 2,
                    menuHighlighted = true,
                    onBackClick = {},
                    onMenuClick = {},
                )
                MockRouterPageBackdrop(modifier = Modifier.weight(1f))
            }
            Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.scrim))
            BrowserMenuSheet(
                state = BrowserMenuSheetState(),
                onAction = {},
                onZoomOut = {},
                onZoomIn = {},
                onSelectTheme = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Preview(name = "Diagnostics Sheet Dark", widthDp = 360, heightDp = 800)
@Composable
private fun DiagnosticsSheetDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            Column(modifier = Modifier.fillMaxSize()) {
                BoardRouterTopBar(
                    address = "192.168.1.250",
                    badge = TopBarBadge.LegacyTls(),
                    tabCount = 2,
                    onBackClick = {},
                    onMenuClick = {},
                )
                MockRouterPageBackdrop(modifier = Modifier.weight(1f))
            }
            Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.scrim))
            DiagnosticsSheet(
                state = DiagnosticsSheetState(),
                onCopyDiagnostics = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Preview(name = "Find On Page Bar Light", widthDp = 360, heightDp = 800)
@Composable
private fun FindOnPageBarLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        Column(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            FindOnPageBar(
                state = FindOnPageBarState(),
                onQueryChange = {},
                onPreviousMatch = {},
                onNextMatch = {},
                onClose = {},
            )
            MockRouterPageBackdrop(modifier = Modifier.weight(1f))
        }
    }
}
