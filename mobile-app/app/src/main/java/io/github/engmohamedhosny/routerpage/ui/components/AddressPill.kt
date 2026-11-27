package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Leading badge shown inside [AddressPill]:
 * - [Local]: internal pages (start, My routers, settings), accent shield + "LOCAL"
 * - [LegacyTls]: router page opened with legacy TLS, warn shield + "TLS 1.0" (or custom version)
 */
sealed interface AddressBadge {
    data object Local : AddressBadge
    data class LegacyTls(val label: String? = null) : AddressBadge
}

/**
 * Top-bar address pill matching desktop's `.addr` pill (`Flow.dc.html` & `HANDOFF.md` §3):
 * rounded glass pill containing the `LOCAL` / `TLS 1.0` shield badge and the address or placeholder.
 *
 * Touch target is at least 48dp tall when [onClick] is provided; visual pill height is 40dp.
 */
@Composable
fun AddressPill(
    address: String,
    badge: AddressBadge,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(R.string.rp_address_placeholder),
    focused: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val palette = RouterPageTheme.palette
    val pillShape = RouterPageTheme.shapes.addressPill
    val badgeShape = RouterPageTheme.shapes.badge
    val fillColor = if (RouterPageTheme.isLowRam) palette.dialog else palette.glass
    val borderColor = if (focused) palette.accent else palette.glassLine

    val badgeBg = when (badge) {
        is AddressBadge.Local -> palette.soft
        is AddressBadge.LegacyTls -> palette.warnSoft
    }
    val badgeFg = when (badge) {
        is AddressBadge.Local -> palette.accent
        is AddressBadge.LegacyTls -> palette.warn
    }
    val badgeText = when (badge) {
        is AddressBadge.Local -> stringResource(R.string.rp_badge_local)
        is AddressBadge.LegacyTls -> badge.label ?: stringResource(R.string.rp_badge_tls_legacy)
    }

    val isPlaceholder = address.isBlank()

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(pillShape)
                .background(fillColor)
                .border(1.dp, borderColor, pillShape)
                .padding(start = 6.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .height(26.dp)
                    .clip(badgeShape)
                    .background(badgeBg)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    painter = painterResource(RpIcons.Shield),
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeFg,
                    maxLines = 1,
                )
            }

            Text(
                text = if (isPlaceholder) placeholder else address,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = if (isPlaceholder) FontWeight.Normal else FontWeight.SemiBold,
                    textDirection = if (isPlaceholder) TextDirection.Content else TextDirection.Ltr,
                ),
                color = if (isPlaceholder) palette.muted else palette.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Preview(name = "AddressPill Light", widthDp = 360, showBackground = true)
@Composable
private fun AddressPillLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AddressPill(address = "", badge = AddressBadge.Local, onClick = {})
                AddressPill(
                    address = "http://192.168.1.250/html/status.html",
                    badge = AddressBadge.LegacyTls(),
                    onClick = {},
                )
            }
        }
    }
}

@Preview(name = "AddressPill Dark", widthDp = 360, showBackground = true)
@Composable
private fun AddressPillDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AddressPill(address = "", badge = AddressBadge.Local, onClick = {})
                AddressPill(
                    address = "http://192.168.1.250/html/status.html",
                    badge = AddressBadge.LegacyTls(),
                    onClick = {},
                )
            }
        }
    }
}

@Preview(name = "AddressPill RTL", widthDp = 360, showBackground = true)
@Composable
private fun AddressPillRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AddressPill(
                        address = "",
                        badge = AddressBadge.Local,
                        placeholder = "عنوان أو IP الراوتر",
                        onClick = {},
                    )
                    AddressPill(
                        address = "http://192.168.1.250/",
                        badge = AddressBadge.LegacyTls(),
                        onClick = {},
                    )
                }
            }
        }
    }
}
