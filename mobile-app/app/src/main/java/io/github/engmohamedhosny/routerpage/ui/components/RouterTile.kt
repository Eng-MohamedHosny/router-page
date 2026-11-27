package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import androidx.compose.foundation.clickable

/**
 * Saved router tile matching desktop `00c My routers` (`Routers.dc.html` & `Flow.dc.html`),
 * adapted for a 2-column grid on a 360dp phone:
 * - Status line ([StatusDot]) at top-start + ⋯ overflow button at top-end (48dp touch target);
 * - Router image slot with a subtle neutral floor shadow ONLY (no purple halo behind routers);
 * - Name (16sp Bold), IP address (13sp muted, tabular numerals, LTR);
 * - Divider + sign-in footer: key icon + "Signs in as {user}" (`accent`), or open-lock icon +
 *   "Asks for sign-in" (`off`).
 * - Default [routerImage] slot renders the 2px-stroke router icon (never a grid).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RouterTile(
    name: String,
    ip: String,
    status: RouterStatus,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    savedSignInUser: String? = null,
    menuOpen: Boolean = false,
    onLongClick: (() -> Unit)? = onMoreClick,
    routerImage: @Composable BoxScope.() -> Unit = {
        Icon(
            painter = painterResource(RpIcons.Router),
            contentDescription = null,
            tint = RouterPageTheme.palette.accent,
            modifier = Modifier.size(44.dp),
        )
    },
) {
    val palette = RouterPageTheme.palette
    val isOffline = status == RouterStatus.Offline
    val hasSignIn = !savedSignInUser.isNullOrBlank()
    val tileCd = stringResource(R.string.rp_tile_open_cd, name, ip)
    val moreCd = stringResource(R.string.rp_tile_more_cd, name)
    val credColor = if (hasSignIn) palette.accent else palette.off
    val credText = if (hasSignIn) {
        stringResource(R.string.rp_tile_signs_in_as, savedSignInUser)
    } else {
        stringResource(R.string.rp_tile_asks_for_sign_in)
    }

    GlassSurface(
        modifier = modifier,
        shape = RouterPageTheme.shapes.tile,
        borderColor = if (menuOpen) palette.accent else palette.glassLine,
        shadowElevation = 14.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = tileCd }
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                StatusDot(
                    status = status,
                    modifier = Modifier.padding(end = 28.dp),
                )

                // Router art slot with neutral floor shadow only (no purple glow).
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .padding(top = 4.dp, bottom = 6.dp)
                        .drawBehind {
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.88f
                            val rx = size.width * 0.40f
                            if (rx > 0f) {
                                scale(scaleX = 1f, scaleY = 0.20f, pivot = Offset(cx, cy)) {
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(palette.floor, Color.Transparent),
                                            center = Offset(cx, cy),
                                            radius = rx,
                                        ),
                                        radius = rx,
                                        center = Offset(cx, cy),
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.alpha(if (isOffline) 0.5f else 1f),
                        contentAlignment = Alignment.Center,
                        content = routerImage,
                    )
                }

                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = palette.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(2.dp))

                Text(
                    text = ip,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        fontFeatureSettings = "tnum",
                        textDirection = TextDirection.Ltr,
                    ),
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(10.dp))

                HorizontalDivider(
                    thickness = 1.dp,
                    color = palette.divider,
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        painter = painterResource(if (hasSignIn) RpIcons.Key else RpIcons.Lock),
                        contentDescription = null,
                        tint = credColor,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = credText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = credColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Overflow ⋯ button anchored at top-end with 48dp touch target.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = moreCd,
                        onClick = onMoreClick,
                    )
                    .padding(top = 6.dp, end = 6.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (menuOpen) palette.hover else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(RpIcons.DotsHorizontal),
                        contentDescription = moreCd,
                        tint = if (menuOpen) palette.fg else palette.muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RouterTileGridPreviewContent() {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RouterTile(
                name = "Home router",
                ip = "192.168.1.250",
                status = RouterStatus.Online,
                savedSignInUser = "admin",
                onClick = {},
                onMoreClick = {},
                modifier = Modifier.weight(1f),
            )
            RouterTile(
                name = "Upstairs extender",
                ip = "192.168.1.3",
                status = RouterStatus.Offline,
                savedSignInUser = null,
                onClick = {},
                onMoreClick = {},
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Preview(name = "RouterTile Light", widthDp = 360, showBackground = true)
@Composable
private fun RouterTileLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        RouterTileGridPreviewContent()
    }
}

@Preview(name = "RouterTile Dark", widthDp = 360, showBackground = true)
@Composable
private fun RouterTileDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        RouterTileGridPreviewContent()
    }
}

@Preview(name = "RouterTile RTL", widthDp = 360, showBackground = true)
@Composable
private fun RouterTileRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RouterTile(
                        name = "راوتر المنزل",
                        ip = "192.168.1.250",
                        status = RouterStatus.Online,
                        savedSignInUser = "admin",
                        onClick = {},
                        onMoreClick = {},
                        modifier = Modifier.weight(1f),
                    )
                    RouterTile(
                        name = "مقوّي الدور العلوي",
                        ip = "192.168.1.3",
                        status = RouterStatus.Offline,
                        savedSignInUser = null,
                        onClick = {},
                        onMoreClick = {},
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
