package io.github.engmohamedhosny.routerpage.ui.screens.dialogs

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardGlassCanvas
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardHeroGlow
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardPrimaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardRouterTopBar
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSecondaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSwitch
import io.github.engmohamedhosny.routerpage.ui.screens.common.MockRouterPageBackdrop
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.common.sheetTopBorder
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

// --------------------------------------------------------------------------- 1. External Link Dialog

@Immutable
data class ExternalLinkDialogState(
    val url: String = "https://consumer.huawei.com/support",
    val routerName: String = "Home router",
)

/**
 * "Open this public link in your browser?" dialog matching `Dialogs.dc.html` (screen A) 1:1.
 */
@Composable
fun ExternalLinkDialog(
    state: ExternalLinkDialogState,
    onCancel: () -> Unit,
    onOpenInBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CenteredActionDialogCard(
        icon = BoardIcons.Globe,
        title = stringResource(R.string.rp_b_dialog_link_title),
        body = stringResource(R.string.rp_b_dialog_link_text),
        boxIcon = BoardIcons.Link,
        boxPrimary = state.url,
        boxSecondary = stringResource(R.string.rp_b_dialog_link_from, state.routerName),
        cancelLabel = stringResource(R.string.rp_b_cancel),
        confirmLabel = stringResource(R.string.rp_b_dialog_link_ok),
        onCancel = onCancel,
        onConfirm = onOpenInBrowser,
        modifier = modifier,
    )
}

// --------------------------------------------------------------------------- 2. Save File Dialog + Toast

@Immutable
data class SaveFileDialogState(
    val routerName: String = "Home router",
    val fileName: String = "config_backup.bin",
    val fileMeta: String = "48 KB · Downloads",
)

/**
 * "Save file" dialog matching `Dialogs.dc.html` (screen B) 1:1.
 */
@Composable
fun SaveFileDialog(
    state: SaveFileDialogState,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CenteredActionDialogCard(
        icon = BoardIcons.Save,
        title = stringResource(R.string.rp_b_dialog_save_title),
        body = stringResource(R.string.rp_b_dialog_save_text, state.routerName),
        boxIcon = BoardIcons.Doc,
        boxPrimary = state.fileName,
        boxSecondary = state.fileMeta,
        cancelLabel = stringResource(R.string.rp_b_cancel),
        confirmLabel = stringResource(R.string.rp_b_dialog_save_ok),
        onCancel = onCancel,
        onConfirm = onSave,
        modifier = modifier,
    )
}

/**
 * Floating "Saved to Downloads" toast with "Open" action matching `Dialogs.dc.html` line 63 1:1.
 */
@Composable
fun FileSavedToast(
    onOpenFile: () -> Unit,
    modifier: Modifier = Modifier,
    message: String = stringResource(R.string.rp_b_dialog_saved_toast),
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .shadow(
                elevation = 14.dp,
                shape = shape,
                clip = false,
                ambientColor = Color(0x2E0A1428),
                spotColor = Color(0x2E0A1428),
            )
            .clip(shape)
            .background(palette.dialog)
            .border(1.dp, palette.glassLine, shape)
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(palette.ok),
        )
        Text(
            text = message,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                color = palette.fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .height(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onOpenFile)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.rp_b_open),
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = palette.accent,
                ),
            )
        }
    }
}

@Composable
private fun CenteredActionDialogCard(
    icon: ImageVector,
    title: String,
    body: String,
    boxIcon: ImageVector,
    boxPrimary: String,
    boxSecondary: String,
    cancelLabel: String,
    confirmLabel: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val cardShape = RoundedCornerShape(26.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = title }
            .shadow(
                elevation = 24.dp,
                shape = cardShape,
                clip = false,
                ambientColor = Color(0x4D000000),
                spotColor = Color(0x4D000000),
            )
            .clip(cardShape)
            .background(palette.dialog)
            .border(1.dp, palette.glassLine, cardShape)
            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 44×44dp soft icon tile, radius 14dp
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.soft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(21.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.02).em,
                    color = palette.fg,
                ),
            )
            Text(
                text = body,
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    lineHeight = 19.5.sp,
                    color = palette.muted,
                ),
            )
        }

        // Info preview box (padding: 10dp 12dp, radius: 13dp, field bg, 1dp glassLine)
        val boxShape = RoundedCornerShape(13.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(boxShape)
                .background(palette.field)
                .border(1.dp, palette.glassLine, boxShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = boxIcon,
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = boxPrimary,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = palette.fg,
                        textDirection = TextDirection.Ltr,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = boxSecondary,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 11.5.sp,
                        color = palette.muted,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Action buttons (end-aligned, gap 10dp, margin-top 2dp, height 46dp, radius 13dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoardSecondaryButton(
                text = cancelLabel,
                onClick = onCancel,
                height = 46.dp,
                cornerRadius = 13.dp,
                horizontalPadding = 16.dp,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                transparent = true,
            )
            BoardPrimaryButton(
                text = confirmLabel,
                onClick = onConfirm,
                height = 46.dp,
                cornerRadius = 13.dp,
                horizontalPadding = 18.dp,
                fontSize = 14.5.sp,
            )
        }
    }
}

// --------------------------------------------------------------------------- 3. Router Pop-up Window Sheet

@Immutable
data class RouterPopupSheetState(
    val routerName: String = "Home router",
    val popupUrl: String = "192.168.1.250/wlan_wps.html",
)

/**
 * Full-height sheet for a pop-up window opened by the router (`Dialogs.dc.html`, screen C).
 * Accepts an arbitrary [content] slot where the orchestrator embeds the popup `RouterWebView`.
 */
@Composable
fun RouterPopupSheet(
    state: RouterPopupSheetState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Not null: the header drags the sheet, and shows the sheets' handle. */
    drag: Modifier? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = RouterPageTheme.palette
    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val title = stringResource(R.string.rp_b_dialog_popup_title, state.routerName)

    Column(
        modifier = modifier
            .fillMaxSize()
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
            .sheetTopBorder(cornerRadius = 24.dp, strokeWidth = 1.dp, color = palette.glassLine),
    ) {
        // Header: height 56dp, gap 6dp, padding-inline: 16dp 4dp, bottom 1dp divider
        Box(drag ?: Modifier) {
        if (drag != null) {
            // over the header's own top padding, so that the board's heights stay
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.track),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        color = palette.fg,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.popupUrl,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 11.5.sp,
                        color = palette.muted,
                        textDirection = TextDirection.Ltr,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                    tint = palette.fg,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.divider)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            content = content,
        )
    }
}

// --------------------------------------------------------------------------- 4. HTTP 401 Sign-in Dialog

@Immutable
data class HttpAuthDialogState(
    val host: String = "192.168.1.3",
    val username: String = "admin",
    val password: String = "password",
    val rememberForRouter: Boolean = true,
    val usernameFocused: Boolean = true,
)

/**
 * HTTP 401 Basic/Digest sign-in dialog matching `Loading.dc.html` (lines 95–111) 1:1.
 */
@Composable
fun HttpAuthDialog(
    state: HttpAuthDialogState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onRememberChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val cardShape = RoundedCornerShape(26.dp)
    val title = stringResource(R.string.rp_b_dialog_auth_title)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = title }
            .shadow(
                elevation = 24.dp,
                shape = cardShape,
                clip = false,
                ambientColor = Color(0x4D000000),
                spotColor = Color(0x4D000000),
            )
            .clip(cardShape)
            .background(palette.dialog)
            .border(1.dp, palette.glassLine, cardShape)
            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 21.sp,
                    letterSpacing = (-0.02).em,
                    color = palette.fg,
                ),
            )
            Text(
                text = stringResource(R.string.rp_b_dialog_auth_text, state.host),
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    lineHeight = 19.5.sp,
                    color = palette.muted,
                ),
            )
        }

        // Username field
        AuthInputField(
            label = stringResource(R.string.rp_b_dialog_auth_user),
            value = state.username,
            onValueChange = onUsernameChange,
            highlighted = state.usernameFocused,
            isPassword = false,
        )

        // Password field
        AuthInputField(
            label = stringResource(R.string.rp_b_dialog_auth_pass),
            value = state.password,
            onValueChange = onPasswordChange,
            highlighted = !state.usernameFocused,
            isPassword = true,
        )

        // Remember switch (44×26dp compact switch, gap 12dp, padding vertical 4dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BoardSwitch(
                checked = state.rememberForRouter,
                onCheckedChange = onRememberChange,
                contentDescriptionLabel = stringResource(R.string.rp_b_dialog_auth_remember),
                width = 44.dp,
                height = 26.dp,
            )
            Text(
                text = stringResource(R.string.rp_b_dialog_auth_remember),
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = palette.fg,
                ),
            )
        }

        // Actions row (end-aligned, gap 10dp, height 46dp, radius 13dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoardSecondaryButton(
                text = stringResource(R.string.rp_b_cancel),
                onClick = onCancel,
                height = 46.dp,
                cornerRadius = 13.dp,
                horizontalPadding = 18.dp,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                transparent = true,
            )
            BoardPrimaryButton(
                text = stringResource(R.string.rp_b_dialog_auth_ok),
                onClick = onSignIn,
                height = 46.dp,
                cornerRadius = 13.dp,
                horizontalPadding = 22.dp,
                fontSize = 14.5.sp,
            )
        }
    }
}

@Composable
private fun AuthInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    highlighted: Boolean,
    isPassword: Boolean,
) {
    val palette = RouterPageTheme.palette
    val fieldShape = RoundedCornerShape(13.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label.uppercase(),
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.08.em,
                color = palette.muted,
            ),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(fieldShape)
                .background(palette.field)
                .border(
                    width = if (highlighted) 2.dp else 1.dp,
                    color = if (highlighted) palette.accent else palette.glassLine,
                    shape = fieldShape,
                )
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (isPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                textStyle = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = palette.fg,
                    textDirection = TextDirection.Ltr,
                ),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = label },
            )
        }
    }
}

// --------------------------------------------------------------------------- 5. Empty States

enum class EmptyStateVariant {
    NoRoutersSaved,
    ScanFoundNothing,
}

@Immutable
data class EmptyStateUiState(
    val variant: EmptyStateVariant,
    val address: String = when (variant) {
        EmptyStateVariant.NoRoutersSaved -> "routerpage://routers"
        EmptyStateVariant.ScanFoundNothing -> "routerpage://welcome"
    },
    val wifiSsid: String? = "Home-5G",
    val showTopBar: Boolean = true,
)

/**
 * Empty states matching `Dialogs.dc.html` (screens D & E) 1:1.
 */
@Composable
fun EmptyStateScreen(
    state: EmptyStateUiState,
    onPrimaryClick: () -> Unit,
    onSecondaryClick: () -> Unit,
    onBack: () -> Unit = {},
    onMenuClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette

    val title: String
    val body: String
    val primaryLabel: String
    val primaryIcon: ImageVector
    val secondaryLabel: String

    when (state.variant) {
        EmptyStateVariant.NoRoutersSaved -> {
            title = stringResource(R.string.rp_b_empty_routers_title)
            body = stringResource(R.string.rp_b_empty_routers_text)
            primaryLabel = stringResource(R.string.rp_b_empty_routers_btn)
            primaryIcon = BoardIcons.Plus24
            secondaryLabel = stringResource(R.string.rp_b_empty_routers_link)
        }

        EmptyStateVariant.ScanFoundNothing -> {
            title = stringResource(R.string.rp_b_empty_scan_title)
            body = if (!state.wifiSsid.isNullOrBlank()) {
                stringResource(R.string.rp_b_empty_scan_text_wifi, state.wifiSsid)
            } else {
                stringResource(R.string.rp_b_empty_scan_text_generic)
            }
            primaryLabel = stringResource(R.string.rp_b_empty_scan_btn)
            primaryIcon = BoardIcons.Retry
            secondaryLabel = stringResource(R.string.rp_b_empty_scan_link)
        }
    }

    BoardGlassCanvas(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (state.showTopBar) {
                BoardRouterTopBar(
                    address = state.address,
                    addressMuted = true,
                    onBackClick = onBack,
                    onMenuClick = onMenuClick,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // Hero visual: 200×140dp with radial glow
                Box(
                    modifier = Modifier.size(width = 200.dp, height = 140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BoardHeroGlow(modifier = Modifier.fillMaxSize())
                    when (state.variant) {
                        EmptyStateVariant.NoRoutersSaved -> {
                            Image(
                                painter = painterResource(RouterArtId.Rezus.drawableRes),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(width = 170.dp, height = 110.dp)
                                    .alpha(0.85f),
                            )
                        }

                        EmptyStateVariant.ScanFoundNothing -> {
                            val tileShape = RoundedCornerShape(30.dp)
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(tileShape)
                                    .background(if (RouterPageTheme.isLowRam) palette.dialog else palette.glass)
                                    .border(1.dp, palette.glassLine, tileShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = BoardIcons.SearchEmpty,
                                    contentDescription = null,
                                    tint = palette.muted,
                                    modifier = Modifier.size(44.dp),
                                )
                            }
                        }
                    }
                }

                Text(
                    text = title,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 23.sp,
                        letterSpacing = (-0.02).em,
                        color = palette.fg,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    text = body,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        lineHeight = 20.9.sp,
                        color = palette.muted,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.padding(top = 8.dp),
                )

                BoardPrimaryButton(
                    text = primaryLabel,
                    onClick = onPrimaryClick,
                    modifier = Modifier.padding(top = 20.dp),
                    height = 50.dp,
                    cornerRadius = 14.dp,
                    horizontalPadding = 22.dp,
                    fontSize = 15.sp,
                    leadingIcon = primaryIcon,
                    leadingIconSize = 16.dp,
                    iconSpacing = 8.dp,
                )

                Box(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onSecondaryClick)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = secondaryLabel,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = palette.accent,
                        ),
                    )
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- Sample WPS Popup Content (for Previews/Tests)

@Composable
internal fun MockWpsPopupContent(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF4F7FB))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "WPS",
                style = TextStyle(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = Color(0xFF1B4A86),
                ),
            )
            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                thickness = 2.dp,
                color = Color(0xFF2A62A8),
            )
        }
        Text(
            text = "Press the WPS button on your device within 2 minutes.",
            style = TextStyle(fontSize = 13.sp, color = Color(0xFF1C2733)),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xFFD3DCE8)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.4f)
                    .height(10.dp)
                    .background(Color(0xFF2A62A8)),
            )
        }
        Box(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE1E8F0))))
                .border(1.dp, Color(0xFF8A9BB3))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                text = "Cancel",
                style = TextStyle(fontSize = 13.sp, color = Color(0xFF1C2733)),
            )
        }
    }
}

// --------------------------------------------------------------------------- Previews

@Preview(name = "External Link Dialog Light", widthDp = 360, heightDp = 800)
@Composable
private fun ExternalLinkDialogLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            Column(modifier = Modifier.fillMaxSize()) {
                BoardRouterTopBar(address = "192.168.1.250", onBackClick = {}, onMenuClick = {})
                Box(modifier = Modifier.weight(1f)) {
                    MockRouterPageBackdrop(showWlanRows = false)
                    Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.scrim))
                }
            }
            ExternalLinkDialog(
                state = ExternalLinkDialogState(),
                onCancel = {},
                onOpenInBrowser = {},
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 230.dp),
            )
        }
    }
}

@Preview(name = "HTTP Auth Dialog Dark", widthDp = 360, heightDp = 800)
@Composable
private fun HttpAuthDialogDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            Column(modifier = Modifier.fillMaxSize()) {
                BoardRouterTopBar(address = "192.168.1.3", onBackClick = {}, onMenuClick = {})
                Box(modifier = Modifier.weight(1f)) {
                    MockRouterPageBackdrop(showWlanRows = false)
                    Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.scrim))
                }
            }
            HttpAuthDialog(
                state = HttpAuthDialogState(),
                onUsernameChange = {},
                onPasswordChange = {},
                onRememberChange = {},
                onCancel = {},
                onSignIn = {},
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 190.dp),
            )
        }
    }
}

@Preview(name = "Empty No Routers Light", widthDp = 360, heightDp = 800)
@Composable
private fun EmptyNoRoutersLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        EmptyStateScreen(
            state = EmptyStateUiState(variant = EmptyStateVariant.NoRoutersSaved),
            onPrimaryClick = {},
            onSecondaryClick = {},
        )
    }
}
