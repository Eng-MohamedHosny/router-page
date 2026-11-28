package io.github.engmohamedhosny.routerpage.ui.screens.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/**
 * Full-screen canvas matching the exact ambient blob geometry in all mobile `.dc.html` boards:
 * - `blobA`: 380dp circle at `inset-inline-start: -170dp; top: 420dp; filter: blur(70px)`
 * - `blobB`: 340dp circle at `inset-inline-end: -150dp; top: -90dp; filter: blur(80px)`
 *
 * Uses radial gradients that simulate the 70px/80px Gaussian blur spread cleanly across API 24–36
 * and hides the blobs on low-RAM devices.
 */
@Composable
fun BoardGlassCanvas(
    modifier: Modifier = Modifier,
    showBlobs: Boolean = !RouterPageTheme.isLowRam,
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
                // blobA: 380dp diameter at start=-170dp, top=420dp -> center at (start+20dp, 610dp)
                val centerAX = if (isRtl) w - 20.dp.toPx() else 20.dp.toPx()
                val centerAY = 610.dp.toPx()
                val radiusA = (190 + 140).dp.toPx() // 190dp radius + ~2σ of 70dp blur
                drawCircle(
                    brush = boardBlobBrush(palette.blobA, Offset(centerAX, centerAY), radiusA),
                    radius = radiusA,
                    center = Offset(centerAX, centerAY),
                )

                // blobB: 340dp diameter at end=-150dp, top=-90dp -> center at (end-20dp, 80dp)
                val centerBX = if (isRtl) 20.dp.toPx() else w - 20.dp.toPx()
                val centerBY = 80.dp.toPx()
                val radiusB = (170 + 160).dp.toPx() // 170dp radius + ~2σ of 80dp blur
                drawCircle(
                    brush = boardBlobBrush(palette.blobB, Offset(centerBX, centerBY), radiusB),
                    radius = radiusB,
                    center = Offset(centerBX, centerBY),
                )
            }
        }
        content()
    }
}

private fun boardBlobBrush(color: Color, center: Offset, radius: Float): Brush {
    val a = color.alpha
    return Brush.radialGradient(
        colorStops = arrayOf(
            0.0f to color,
            0.38f to color.copy(alpha = a * 0.82f),
            0.64f to color.copy(alpha = a * 0.36f),
            0.84f to color.copy(alpha = a * 0.10f),
            1.0f to Color.Transparent,
        ),
        center = center,
        radius = radius,
    )
}

/**
 * Primary action button matching the mobile `.dc.html` boards 1:1:
 * - Light: solid `accent` fill, `onAccent` white text, no border.
 * - Dark: frosted `rgba(255,255,255,.05)` fill, `accent` `#5CC6FF` text, 1dp `glassLine` border.
 */
@Composable
fun BoardPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    cornerRadius: Dp = 14.dp,
    horizontalPadding: Dp = 18.dp,
    fontSize: TextUnit = 15.sp,
    leadingIcon: ImageVector? = null,
    leadingIconSize: Dp = 15.dp,
    trailingIcon: ImageVector? = null,
    trailingIconSize: Dp = 16.dp,
    iconSpacing: Dp = 8.dp,
    enabled: Boolean = true,
) {
    val colors = rememberBoardColors()
    val shape = RoundedCornerShape(cornerRadius)

    Row(
        modifier = modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(colors.btnBg)
            .then(
                if (colors.btnBorder != null) {
                    Modifier.border(1.dp, colors.btnBorder, shape)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(iconSpacing, Alignment.CenterHorizontally),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = colors.btnFg,
                modifier = Modifier.size(leadingIconSize),
            )
        }
        Text(
            text = text,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
                color = colors.btnFg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = colors.btnFg,
                modifier = Modifier.size(trailingIconSize),
            )
        }
    }
}

/**
 * Secondary frosted/ghost button matching the mobile `.dc.html` boards 1:1.
 */
@Composable
fun BoardSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    cornerRadius: Dp = 14.dp,
    horizontalPadding: Dp = 18.dp,
    fontSize: TextUnit = 14.5.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    transparent: Boolean = false,
    leadingIcon: ImageVector? = null,
    leadingIconSize: Dp = 16.dp,
    enabled: Boolean = true,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(cornerRadius)
    val fill = when {
        transparent -> Color.Transparent
        RouterPageTheme.isLowRam -> palette.dialog
        else -> palette.chip
    }

    Row(
        modifier = modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(fill)
            .border(1.dp, palette.glassLine, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = palette.fg,
                modifier = Modifier.size(leadingIconSize),
            )
        }
        Text(
            text = text,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = fontWeight,
                fontSize = fontSize,
                color = palette.fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Custom pill toggle switch matching `.dc.html` switches:
 * - Standard (Onboarding & Settings): `48×28dp`, radius `14dp`, padding `3dp`, `22dp` white knob.
 * - Compact (HTTP 401 dialog): `44×26dp`, radius `13dp`, padding `3dp`, `20dp` white knob.
 */
@Composable
fun BoardSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDescriptionLabel: String,
    modifier: Modifier = Modifier,
    width: Dp = 48.dp,
    height: Dp = 28.dp,
) {
    val palette = RouterPageTheme.palette
    val knobSize = height - 6.dp
    val trackShape = RoundedCornerShape(height / 2)

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(trackShape)
            .background(if (checked) palette.accent else palette.track)
            .semantics {
                contentDescription = contentDescriptionLabel
                stateDescription = if (checked) "On" else "Off"
            }
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(knobSize)
                .shadow(
                    elevation = 2.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color(0x40000000),
                    spotColor = Color(0x40000000),
                )
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * Address pill badge configuration for [BoardRouterTopBar].
 */
sealed interface TopBarBadge {
    data object None : TopBarBadge
    data object Error : TopBarBadge
    data class LegacyTls(val label: String = "TLS 1.0") : TopBarBadge
    data class Local(val label: String = "LOCAL") : TopBarBadge
}

/**
 * 56dp mobile router-view top bar matching `Errors.dc.html`, `Sheets.dc.html`, and
 * `Dialogs.dc.html` 1:1.
 */
@Composable
fun BoardRouterTopBar(
    address: String,
    onBackClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: TopBarBadge = TopBarBadge.None,
    addressMuted: Boolean = false,
    tabCount: Int? = null,
    onTabCountClick: (() -> Unit)? = null,
    menuHighlighted: Boolean = false,
    bottomErrorLine: Boolean = false,
    loadingProgress: Float? = null,
) {
    val palette = RouterPageTheme.palette
    val colors = rememberBoardColors()
    val pillShape = RoundedCornerShape(20.dp)
    val toolbarBg = if (RouterPageTheme.isLowRam) palette.dialog else palette.toolbar

    Box(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(toolbarBg)
                    .padding(start = 2.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onBackClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.BackChevron,
                        contentDescription = stringResource(R.string.rp_b_back),
                        tint = palette.fg,
                        modifier = Modifier.size(20.dp),
                    )
                }

                // Address pill
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .then(
                            if (colors.pillShadow != Color.Transparent) {
                                Modifier.shadow(
                                    elevation = 1.dp,
                                    shape = pillShape,
                                    clip = false,
                                    ambientColor = colors.pillShadow,
                                    spotColor = colors.pillShadow,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clip(pillShape)
                        .background(colors.pillBg)
                        .border(1.dp, colors.pillLine, pillShape)
                        .padding(
                            horizontal = if (badge is TopBarBadge.None) 12.dp else 6.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (badge) {
                        TopBarBadge.None -> Unit
                        TopBarBadge.Error -> {
                            Row(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(palette.badSoft)
                                    .padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = BoardIcons.Close26,
                                    contentDescription = null,
                                    tint = palette.bad,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = stringResource(R.string.rp_b_error_badge),
                                    style = TextStyle(
                                        fontFamily = PlusJakartaSans,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                        letterSpacing = 0.06.em,
                                        color = palette.bad,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }

                        is TopBarBadge.LegacyTls -> {
                            Row(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(palette.warnSoft)
                                    .padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = BoardIcons.Shield24,
                                    contentDescription = null,
                                    tint = palette.warn,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = badge.label,
                                    style = TextStyle(
                                        fontFamily = PlusJakartaSans,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                        letterSpacing = 0.06.em,
                                        color = palette.warn,
                                        textDirection = TextDirection.Ltr,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }

                        is TopBarBadge.Local -> {
                            Row(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(palette.soft)
                                    .padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = BoardIcons.Shield24,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = badge.label,
                                    style = TextStyle(
                                        fontFamily = PlusJakartaSans,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                        letterSpacing = 0.06.em,
                                        color = palette.accent,
                                        textDirection = TextDirection.Ltr,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Text(
                        text = address,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = if (addressMuted) palette.muted else palette.fg,
                            textDirection = TextDirection.Ltr,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (tabCount != null) {
                    val tabShape = RoundedCornerShape(8.dp)
                    val tabCd = stringResource(R.string.rp_tabs_count_cd, tabCount)
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .semantics { contentDescription = tabCd }
                            .clickable(
                                enabled = onTabCountClick != null,
                                role = Role.Button,
                                onClick = { onTabCountClick?.invoke() },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(tabShape)
                                .background(colors.tabCountBg)
                                .border(colors.tabCountBorderWidth, colors.tabCountLine, tabShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (tabCount > 99) "99+" else tabCount.toString(),
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.5.sp,
                                    color = colors.tabCountFg,
                                    fontFeatureSettings = "tnum",
                                    textDirection = TextDirection.Ltr,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (menuHighlighted) palette.soft else Color.Transparent)
                        .clickable(role = Role.Button, onClick = onMenuClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.DotsVertical,
                        contentDescription = stringResource(R.string.rp_b_menu),
                        tint = palette.fg,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = palette.glassLine)
        }

        if (bottomErrorLine || (loadingProgress != null && loadingProgress > 0f)) {
            val lineColor = if (bottomErrorLine) palette.bad else palette.accent
            val frac = if (bottomErrorLine) 1f else loadingProgress!!.coerceIn(0f, 1f)
            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Canvas(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(6.dp),
            ) {
                val lineH = 2.dp.toPx()
                val fillW = size.width * frac
                val startX = if (isRtl) size.width - fillW else 0f
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lineColor.copy(alpha = 0.42f),
                            lineColor.copy(alpha = 0.12f),
                            Color.Transparent,
                        ),
                        startY = lineH,
                        endY = size.height,
                    ),
                    topLeft = Offset(startX, lineH),
                    size = Size(fillW, size.height - lineH),
                )
                drawRect(
                    color = lineColor,
                    topLeft = Offset(startX, 0f),
                    size = Size(fillW, lineH),
                )
            }
        }
    }
}

/**
 * Draws a 1dp top-only rounded edge border matching CSS `border-top: 1px solid glassLine` on
 * `border-radius: 24px 24px 0 0` bottom sheets (without stroking the vertical left/right edges).
 */
fun Modifier.sheetTopBorder(
    cornerRadius: Dp,
    strokeWidth: Dp,
    color: Color,
): Modifier = drawWithContent {
    drawContent()
    val strokePx = strokeWidth.toPx()
    val half = strokePx / 2f
    val r = cornerRadius.toPx().coerceAtMost(size.width / 2f)
    val path = Path().apply {
        moveTo(half, r)
        arcTo(
            rect = Rect(left = half, top = half, right = r * 2f - half, bottom = r * 2f - half),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false,
        )
        lineTo(size.width - r, half)
        arcTo(
            rect = Rect(
                left = size.width - r * 2f + half,
                top = half,
                right = size.width - half,
                bottom = r * 2f - half,
            ),
            startAngleDegrees = 270f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false,
        )
    }
    drawPath(path = path, color = color, style = Stroke(width = strokePx))
}

/**
 * Radial ambient glow placed behind hero art on Onboarding and Empty State screens
 * (`radial-gradient(closest-side, glow, transparent)`).
 */
@Composable
fun BoardHeroGlow(
    modifier: Modifier = Modifier,
) {
    val glow = RouterPageTheme.palette.glow
    Canvas(modifier = modifier) {
        val radius = minOf(size.width, size.height) / 2f
        if (radius > 0f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glow, glow.copy(alpha = glow.alpha * 0.45f), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
    }
}

/**
 * Simple realistic Huawei HG531 router page backdrop used solely by previews and screenshot tests
 * to match the background context in `Sheets.dc.html` and `Dialogs.dc.html`.
 */
@Composable
fun MockRouterPageBackdrop(
    modifier: Modifier = Modifier,
    showWlanRows: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFE6EBF2)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF2A62A8), Color(0xFF1B4A86))),
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "HUAWEI",
                style = TextStyle(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = Color.White,
                ),
            )
            if (showWlanRows) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "HG531 V1",
                    style = TextStyle(
                        fontWeight = FontWeight.Normal,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.85f),
                    ),
                )
            }
        }
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showWlanRows) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFFF9F1C))
                                .padding(horizontal = 2.dp),
                        ) {
                            Text(
                                text = "WLAN",
                                style = TextStyle(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = Color(0xFF1B4A86),
                                ),
                            )
                        }
                        Text(
                            text = " Settings",
                            style = TextStyle(
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFF1B4A86),
                            ),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(thickness = 2.dp, color = Color(0xFF2A62A8))
                }
                MockWlanRow(prefix = "Enable ", highlight = "WLAN", suffix = ": On")
                MockWlanRow(prefix = "SSID: Home-5G")
                MockWlanRow(highlight = "WLAN", suffix = " security: WPA2-PSK")
                MockWlanRow(prefix = "Channel: Auto (6)")
                MockWlanRow(highlight = "WLAN", suffix = " isolation: Off")
                MockWlanRow(prefix = "WPS: Off")
                MockWlanRow(prefix = "Max clients: 32")
            } else {
                repeat(4) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

@Composable
private fun MockWlanRow(
    prefix: String = "",
    highlight: String? = null,
    suffix: String = "",
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix.isNotEmpty()) {
            Text(
                text = prefix,
                style = TextStyle(fontSize = 13.sp, color = Color(0xFF1C2733)),
            )
        }
        if (highlight != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFFFFE58A))
                    .padding(horizontal = 1.dp),
            ) {
                Text(
                    text = highlight,
                    style = TextStyle(fontSize = 13.sp, color = Color(0xFF1C2733)),
                )
            }
        }
        if (suffix.isNotEmpty()) {
            Text(
                text = suffix,
                style = TextStyle(fontSize = 13.sp, color = Color(0xFF1C2733)),
            )
        }
    }
}
