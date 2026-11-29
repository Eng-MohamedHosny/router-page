package io.github.engmohamedhosny.routerpage.ui.screens.errors

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.RouterArt
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.GlassSurface
import io.github.engmohamedhosny.routerpage.ui.components.PageSecurity
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardGlassCanvas
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardPrimaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSecondaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.common.rememberBoardColors
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.web.RouterError

/**
 * Error page visual variants matching `Errors.dc.html` (the 5 board screens) plus dedicated
 * mappings for all proxy error codes defined in `web/RouterError.kt`.
 */
enum class ErrorPageVariant {
    /** Proxy codes: `unreachable`, `timeout`, `dns` (Board screen A). */
    CantReach,

    /** Proxy code: `no-lan-network` (Board screen B). */
    WifiOff,

    /** Proxy code: `vpn-lockdown` (Board screen C). */
    VpnBlocking,

    /** Platform state: `local-network-denied` (Board screen D). */
    LocalNetworkPermissionDenied,

    /** Platform state: `webview-too-old` (Board screen E). */
    WebViewTooOld,

    /** Proxy code: `out-of-scope`. */
    OutOfScope,

    /** Proxy code: `tls-handshake`. */
    TlsHandshake,

    /** Proxy code: `pin-mismatch`. */
    CertificateChanged,

    /** Proxy code: `bad-response`. */
    BadResponse,
}

enum class ErrorTipAction {
    ScanNetwork,
    OpenWifiSettings,
    AllowLocalNetwork,
}

enum class ErrorPrimaryAction {
    TryAgain,
    OpenSettings,
    UpdateWebView,
    OpenInBrowser,
}

enum class ErrorSecondaryAction {
    EditRouter,
    NotNow,
    OpenHttps,
    CopyReport,
}

@Immutable
data class RouterErrorPageState(
    val errorCode: String,
    val variant: ErrorPageVariant,
    val address: String,
    val routerName: String = address,
    val routerArt: RouterArtId = RouterArtId.Black3c,
    val wifiSsid: String? = null,
    val wifiSubnet: String? = null,
    val waitedSeconds: Int = 5,
    val currentWebViewVersion: Int = 95,
    val minWebViewVersion: Int = 108,
    val fallbackExplanation: String? = null,
    /** The scheme of the page that failed ([address] carries none); null when not known. */
    val scheme: String? = null,
) {
    /** Only a router page that failed over plain http has https left to try. */
    val offersHttps: Boolean
        get() = scheme.equals("http", ignoreCase = true) &&
            (variant == ErrorPageVariant.CantReach || variant == ErrorPageVariant.BadResponse)

    companion object {
        const val CODE_LOCAL_NETWORK_DENIED = "local-network-denied"
        const val CODE_WEBVIEW_TOO_OLD = "webview-too-old"

        /**
         * Maps any proxy `X-RouterPage-Error` / `web/RouterError.kt` code (or platform error code)
         * plus page details into a typed [RouterErrorPageState].
         */
        fun fromProxyError(
            errorCode: String,
            address: String,
            routerName: String = address,
            routerArt: RouterArtId = RouterArtId.Black3c,
            wifiSsid: String? = null,
            wifiSubnet: String? = null,
            waitedSeconds: Int = 5,
            currentWebViewVersion: Int = 95,
            minWebViewVersion: Int = 108,
            scheme: String? = null,
        ): RouterErrorPageState {
            val normalized = errorCode.trim().lowercase()
            val variant = when (normalized) {
                "no-lan-network" -> ErrorPageVariant.WifiOff
                "vpn-lockdown" -> ErrorPageVariant.VpnBlocking
                CODE_LOCAL_NETWORK_DENIED -> ErrorPageVariant.LocalNetworkPermissionDenied
                CODE_WEBVIEW_TOO_OLD -> ErrorPageVariant.WebViewTooOld
                "out-of-scope" -> ErrorPageVariant.OutOfScope
                "tls-handshake" -> ErrorPageVariant.TlsHandshake
                "pin-mismatch" -> ErrorPageVariant.CertificateChanged
                "bad-response" -> ErrorPageVariant.BadResponse
                "unreachable", "timeout", "dns" -> ErrorPageVariant.CantReach
                else -> ErrorPageVariant.CantReach
            }
            val fallback = if (
                normalized !in setOf(
                    "no-lan-network",
                    "vpn-lockdown",
                    CODE_LOCAL_NETWORK_DENIED,
                    CODE_WEBVIEW_TOO_OLD,
                    "out-of-scope",
                    "tls-handshake",
                    "pin-mismatch",
                    "bad-response",
                    "unreachable",
                    "timeout",
                    "dns",
                )
            ) {
                RouterError.fromProxyCode(normalized)?.explanation
            } else {
                null
            }
            return RouterErrorPageState(
                errorCode = normalized,
                variant = variant,
                address = address,
                routerName = routerName,
                routerArt = routerArt,
                wifiSsid = wifiSsid,
                wifiSubnet = wifiSubnet,
                waitedSeconds = waitedSeconds,
                currentWebViewVersion = currentWebViewVersion,
                minWebViewVersion = minWebViewVersion,
                fallbackExplanation = fallback,
                scheme = scheme,
            )
        }
    }
}

private data class ResolvedTip(
    val title: String,
    val text: String,
    val buttonLabel: String? = null,
    val action: ErrorTipAction? = null,
)

private enum class ErrorBadgeTone { Bad, Warn, Accent }

private data class ResolvedErrorPresentation(
    val useRouterImage: Boolean,
    val icon: ImageVector?,
    val badgeTone: ErrorBadgeTone,
    val badgeIcon: ImageVector,
    val title: String,
    val body: String,
    val tips: List<ResolvedTip>,
    val primaryLabel: String,
    val primaryIcon: ImageVector,
    val primaryAction: ErrorPrimaryAction,
    val secondaryLabel: String,
    val secondaryAction: ErrorSecondaryAction,
)

/**
 * Stateless M8 Error screen matching `docs/mobile/design-handoff/project/Errors.dc.html` 1:1.
 */
@Composable
fun RouterErrorScreen(
    state: RouterErrorPageState,
    tabCount: Int,
    topBar: TopBarCallbacks,
    onPrimaryAction: (ErrorPrimaryAction) -> Unit,
    onSecondaryAction: (ErrorSecondaryAction) -> Unit,
    onTipAction: (ErrorTipAction) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val colors = rememberBoardColors()
    val spec = resolvePresentation(state)

    val badgeBg = when (spec.badgeTone) {
        ErrorBadgeTone.Bad -> palette.bad
        ErrorBadgeTone.Warn -> palette.warn
        ErrorBadgeTone.Accent -> palette.accent
    }

    BoardGlassCanvas(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // the router page's own bar: the address can be edited and the tabs reached
            BrowserTopBar(
                state = TopBarState(AddressPillContent.Page(PageSecurity.Error, state.address), tabCount),
                callbacks = topBar,
            )

            // Content area: padding: 66dp 12dp 0; hero overlaps top of card by 48dp -> top 18dp
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 18.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Main glass card starts 48dp below hero top (= 66dp from top bar)
                    GlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 48.dp),
                        shape = RoundedCornerShape(28.dp),
                        blurRadius = 30.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 70.dp, bottom = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = spec.title,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 23.sp,
                                    lineHeight = 27.6.sp,
                                    letterSpacing = (-0.02).em,
                                    color = palette.fg,
                                    textAlign = TextAlign.Center,
                                ),
                            )
                            Text(
                                text = spec.body,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.25.sp,
                                    color = palette.muted,
                                    textAlign = TextAlign.Center,
                                ),
                                modifier = Modifier.padding(top = 6.dp),
                            )

                            // Numbered tips list (margin-top: 16dp, gap: 8dp)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                spec.tips.forEachIndexed { idx, tip ->
                                    val tipShape = RoundedCornerShape(16.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(tipShape)
                                            .background(palette.chip)
                                            .border(1.dp, palette.glassLine, tipShape)
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.soft),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = (idx + 1).toString(),
                                                    style = TextStyle(
                                                        fontFamily = PlusJakartaSans,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 12.5.sp,
                                                        color = palette.accent,
                                                    ),
                                                )
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = tip.title,
                                                    style = TextStyle(
                                                        fontFamily = PlusJakartaSans,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.5.sp,
                                                        color = palette.fg,
                                                    ),
                                                )
                                                Text(
                                                    text = tip.text,
                                                    style = TextStyle(
                                                        fontFamily = PlusJakartaSans,
                                                        fontWeight = FontWeight.Normal,
                                                        fontSize = 12.sp,
                                                        lineHeight = 17.4.sp,
                                                        color = palette.muted,
                                                    ),
                                                )
                                            }
                                        }

                                        if (tip.buttonLabel != null && tip.action != null) {
                                            val btnShape = RoundedCornerShape(12.dp)
                                            Box(
                                                modifier = Modifier
                                                    .padding(start = 38.dp)
                                                    .height(40.dp)
                                                    .clip(btnShape)
                                                    .background(colors.chipStrong)
                                                    .border(1.dp, palette.glassLine, btnShape)
                                                    .clickable(role = Role.Button) {
                                                        onTipAction(tip.action)
                                                    }
                                                    .padding(horizontal = 14.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = tip.buttonLabel,
                                                    style = TextStyle(
                                                        fontFamily = PlusJakartaSans,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.sp,
                                                        color = palette.fg,
                                                    ),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Primary (flex 1.3) + Secondary (flex 1) buttons (margin-top: 14dp, gap: 10dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BoardPrimaryButton(
                                    text = spec.primaryLabel,
                                    onClick = { onPrimaryAction(spec.primaryAction) },
                                    modifier = Modifier.weight(1.3f),
                                    height = 48.dp,
                                    cornerRadius = 14.dp,
                                    horizontalPadding = 12.dp,
                                    fontSize = 14.5.sp,
                                    leadingIcon = spec.primaryIcon,
                                    leadingIconSize = 15.dp,
                                    iconSpacing = 8.dp,
                                )
                                BoardSecondaryButton(
                                    text = spec.secondaryLabel,
                                    onClick = { onSecondaryAction(spec.secondaryAction) },
                                    modifier = Modifier.weight(1f),
                                    height = 48.dp,
                                    cornerRadius = 14.dp,
                                    horizontalPadding = 12.dp,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            // More ways on, in the secondary style (gap: 10dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (state.offersHttps) {
                                    ExtraAction(R.string.rp_b_error_open_https) {
                                        onSecondaryAction(ErrorSecondaryAction.OpenHttps)
                                    }
                                }
                                ExtraAction(R.string.rp_b_error_copy_report) {
                                    onSecondaryAction(ErrorSecondaryAction.CopyReport)
                                }
                            }
                        }
                    }

                    // Floating hero badge box (140×110dp, centered horizontally, top = 0 = -48dp from card)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .size(width = 140.dp, height = 110.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (spec.useRouterImage) {
                            val grayMatrix = ColorMatrix().apply { setToSaturation(0.1f) }
                            val art = Modifier.size(width = 130.dp, height = 100.dp)
                            val image = state.routerArt.image
                            if (image != null) {
                                RouterArt(image, art, alpha = 0.7f, colorFilter = ColorFilter.colorMatrix(grayMatrix))
                            } else {
                                Image(
                                    painter = painterResource(state.routerArt.drawableRes),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    colorFilter = ColorFilter.colorMatrix(grayMatrix),
                                    modifier = art.alpha(0.7f),
                                )
                            }
                        } else if (spec.icon != null) {
                            val iconTileShape = RoundedCornerShape(26.dp)
                            Box(
                                modifier = Modifier
                                    .size(88.dp)
                                    .shadow(
                                        elevation = 12.dp,
                                        shape = iconTileShape,
                                        clip = false,
                                        ambientColor = palette.cardShadow,
                                        spotColor = palette.cardShadow,
                                    )
                                    .clip(iconTileShape)
                                    .background(palette.dialog)
                                    .border(1.dp, palette.glassLine, iconTileShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = spec.icon,
                                    contentDescription = null,
                                    tint = palette.muted,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                        }

                        // Status circle badge (34dp, 3dp bg border, inset-inline-end: 14dp, bottom: 2dp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 2.dp)
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(palette.bg)
                                .padding(3.dp)
                                .clip(CircleShape)
                                .background(badgeBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = spec.badgeIcon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.ExtraAction(label: Int, onClick: () -> Unit) {
    BoardSecondaryButton(
        text = stringResource(label),
        onClick = onClick,
        modifier = Modifier.weight(1f),
        height = 48.dp,
        cornerRadius = 14.dp,
        horizontalPadding = 12.dp,
        fontSize = 14.5.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun resolvePresentation(state: RouterErrorPageState): ResolvedErrorPresentation {
    return when (state.variant) {
        ErrorPageVariant.CantReach -> {
            val body = state.fallbackExplanation ?: if (state.errorCode == "dns") {
                stringResource(R.string.rp_b_error_cant_reach_dns, state.address)
            } else {
                stringResource(
                    R.string.rp_b_error_cant_reach_timeout,
                    state.address,
                    state.waitedSeconds,
                )
            }
            val tip2Text = if (!state.wifiSsid.isNullOrBlank() && !state.wifiSubnet.isNullOrBlank()) {
                stringResource(
                    R.string.rp_b_error_cant_reach_tip2_x_wifi,
                    state.wifiSsid,
                    state.wifiSubnet,
                    state.address,
                )
            } else {
                stringResource(R.string.rp_b_error_cant_reach_tip2_x_generic, state.address)
            }
            ResolvedErrorPresentation(
                useRouterImage = true,
                icon = null,
                badgeTone = ErrorBadgeTone.Bad,
                badgeIcon = BoardIcons.Close30,
                title = stringResource(R.string.rp_b_error_cant_reach_title, state.routerName),
                body = body,
                tips = listOf(
                    ResolvedTip(
                        title = stringResource(R.string.rp_b_error_cant_reach_tip1_t),
                        text = stringResource(R.string.rp_b_error_cant_reach_tip1_x),
                    ),
                    ResolvedTip(
                        title = stringResource(R.string.rp_b_error_cant_reach_tip2_t),
                        text = tip2Text,
                    ),
                    ResolvedTip(
                        title = stringResource(R.string.rp_b_error_cant_reach_tip3_t),
                        text = stringResource(R.string.rp_b_error_cant_reach_tip3_x),
                        buttonLabel = stringResource(R.string.rp_b_error_scan_network),
                        action = ErrorTipAction.ScanNetwork,
                    ),
                ),
                primaryLabel = stringResource(R.string.rp_b_try_again),
                primaryIcon = BoardIcons.Retry,
                primaryAction = ErrorPrimaryAction.TryAgain,
                secondaryLabel = stringResource(R.string.rp_b_error_edit_router),
                secondaryAction = ErrorSecondaryAction.EditRouter,
            )
        }

        ErrorPageVariant.WifiOff -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.WifiOff,
            badgeTone = ErrorBadgeTone.Warn,
            badgeIcon = BoardIcons.Bang30,
            title = stringResource(R.string.rp_b_error_wifi_off_title),
            body = stringResource(R.string.rp_b_error_wifi_off_text),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_wifi_off_tip1_t),
                    text = stringResource(R.string.rp_b_error_wifi_off_tip1_x),
                    buttonLabel = stringResource(R.string.rp_b_error_wifi_settings),
                    action = ErrorTipAction.OpenWifiSettings,
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_wifi_off_tip2_t),
                    text = stringResource(R.string.rp_b_error_wifi_off_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_try_again),
            primaryIcon = BoardIcons.Retry,
            primaryAction = ErrorPrimaryAction.TryAgain,
            secondaryLabel = stringResource(R.string.rp_b_not_now),
            secondaryAction = ErrorSecondaryAction.NotNow,
        )

        ErrorPageVariant.VpnBlocking -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.VpnShield,
            badgeTone = ErrorBadgeTone.Warn,
            badgeIcon = BoardIcons.Bang30,
            title = stringResource(R.string.rp_b_error_vpn_title),
            body = stringResource(R.string.rp_b_error_vpn_text),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_vpn_tip1_t),
                    text = stringResource(R.string.rp_b_error_vpn_tip1_x),
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_vpn_tip2_t),
                    text = stringResource(R.string.rp_b_error_vpn_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_try_again),
            primaryIcon = BoardIcons.Retry,
            primaryAction = ErrorPrimaryAction.TryAgain,
            secondaryLabel = stringResource(R.string.rp_b_not_now),
            secondaryAction = ErrorSecondaryAction.NotNow,
        )

        ErrorPageVariant.LocalNetworkPermissionDenied -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.Pin,
            badgeTone = ErrorBadgeTone.Warn,
            badgeIcon = BoardIcons.Bang30,
            title = stringResource(R.string.rp_b_error_perm_title),
            body = stringResource(R.string.rp_b_error_perm_text),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_perm_tip1_t),
                    text = stringResource(R.string.rp_b_error_perm_tip1_x),
                    buttonLabel = stringResource(R.string.rp_b_allow),
                    action = ErrorTipAction.AllowLocalNetwork,
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_perm_tip2_t),
                    text = stringResource(R.string.rp_b_error_perm_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_error_open_settings),
            primaryIcon = BoardIcons.Gear24,
            primaryAction = ErrorPrimaryAction.OpenSettings,
            secondaryLabel = stringResource(R.string.rp_b_not_now),
            secondaryAction = ErrorSecondaryAction.NotNow,
        )

        ErrorPageVariant.WebViewTooOld -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.WebWindow,
            badgeTone = ErrorBadgeTone.Accent,
            badgeIcon = BoardIcons.ArrowUp30,
            title = stringResource(R.string.rp_b_error_webview_title),
            body = stringResource(
                R.string.rp_b_error_webview_text,
                state.minWebViewVersion,
                state.currentWebViewVersion,
            ),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_webview_tip1_t),
                    text = stringResource(R.string.rp_b_error_webview_tip1_x),
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_webview_tip2_t),
                    text = stringResource(R.string.rp_b_error_webview_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_error_update),
            primaryIcon = BoardIcons.ArrowUp24,
            primaryAction = ErrorPrimaryAction.UpdateWebView,
            secondaryLabel = stringResource(R.string.rp_b_not_now),
            secondaryAction = ErrorSecondaryAction.NotNow,
        )

        ErrorPageVariant.OutOfScope -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.Globe18,
            badgeTone = ErrorBadgeTone.Warn,
            badgeIcon = BoardIcons.Bang30,
            title = stringResource(R.string.rp_b_error_scope_title),
            body = stringResource(R.string.rp_b_error_scope_text, state.address),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_scope_tip1_t),
                    text = stringResource(R.string.rp_b_error_scope_tip1_x),
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_scope_tip2_t),
                    text = stringResource(R.string.rp_b_error_scope_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_error_open_in_browser),
            primaryIcon = BoardIcons.ArrowForward,
            primaryAction = ErrorPrimaryAction.OpenInBrowser,
            secondaryLabel = stringResource(R.string.rp_b_not_now),
            secondaryAction = ErrorSecondaryAction.NotNow,
        )

        ErrorPageVariant.TlsHandshake -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.Shield18,
            badgeTone = ErrorBadgeTone.Bad,
            badgeIcon = BoardIcons.Close30,
            title = stringResource(R.string.rp_b_error_tls_title),
            body = stringResource(R.string.rp_b_error_tls_text, state.address),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_tls_tip1_t),
                    text = stringResource(R.string.rp_b_error_tls_tip1_x),
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_tls_tip2_t),
                    text = stringResource(R.string.rp_b_error_tls_tip2_x, state.address),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_try_again),
            primaryIcon = BoardIcons.Retry,
            primaryAction = ErrorPrimaryAction.TryAgain,
            secondaryLabel = stringResource(R.string.rp_b_error_edit_router),
            secondaryAction = ErrorSecondaryAction.EditRouter,
        )

        ErrorPageVariant.CertificateChanged -> ResolvedErrorPresentation(
            useRouterImage = false,
            icon = BoardIcons.Shield18,
            badgeTone = ErrorBadgeTone.Bad,
            badgeIcon = BoardIcons.Bang30,
            title = stringResource(R.string.rp_b_error_pin_title),
            body = stringResource(R.string.rp_b_error_pin_text, state.routerName, state.address),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_pin_tip1_t),
                    text = stringResource(R.string.rp_b_error_pin_tip1_x),
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_pin_tip2_t),
                    text = stringResource(R.string.rp_b_error_pin_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_try_again),
            primaryIcon = BoardIcons.Retry,
            primaryAction = ErrorPrimaryAction.TryAgain,
            secondaryLabel = stringResource(R.string.rp_b_error_edit_router),
            secondaryAction = ErrorSecondaryAction.EditRouter,
        )

        ErrorPageVariant.BadResponse -> ResolvedErrorPresentation(
            useRouterImage = true,
            icon = null,
            badgeTone = ErrorBadgeTone.Bad,
            badgeIcon = BoardIcons.Close30,
            title = stringResource(R.string.rp_b_error_bad_resp_title, state.routerName),
            body = stringResource(R.string.rp_b_error_bad_resp_text, state.address),
            tips = listOf(
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_bad_resp_tip1_t),
                    text = stringResource(R.string.rp_b_error_bad_resp_tip1_x),
                ),
                ResolvedTip(
                    title = stringResource(R.string.rp_b_error_bad_resp_tip2_t),
                    text = stringResource(R.string.rp_b_error_bad_resp_tip2_x),
                ),
            ),
            primaryLabel = stringResource(R.string.rp_b_try_again),
            primaryIcon = BoardIcons.Retry,
            primaryAction = ErrorPrimaryAction.TryAgain,
            secondaryLabel = stringResource(R.string.rp_b_error_edit_router),
            secondaryAction = ErrorSecondaryAction.EditRouter,
        )
    }
}

@Preview(name = "Error CantReach Light", widthDp = 360, heightDp = 800)
@Composable
private fun ErrorCantReachLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        RouterErrorScreen(
            state = RouterErrorPageState.fromProxyError(
                errorCode = "timeout",
                address = "192.168.1.3",
                routerName = "Upstairs extender",
                wifiSsid = "Home-5G",
                wifiSubnet = "192.168.1.x",
            ),
            tabCount = 1,
            topBar = TopBarCallbacks(),
            onPrimaryAction = {},
            onSecondaryAction = {},
        )
    }
}

@Preview(name = "Error VPN Dark", widthDp = 360, heightDp = 800)
@Composable
private fun ErrorVpnDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        RouterErrorScreen(
            state = RouterErrorPageState.fromProxyError(
                errorCode = "vpn-lockdown",
                address = "192.168.1.3",
            ),
            tabCount = 1,
            topBar = TopBarCallbacks(),
            onPrimaryAction = {},
            onSecondaryAction = {},
        )
    }
}
