package io.github.engmohamedhosny.routerpage.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import io.github.engmohamedhosny.routerpage.ui.components.RpIcons
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.GlassSurface
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardGlassCanvas
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSwitch
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.theme.MidnightTheme
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.SkyTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeOption
import io.github.engmohamedhosny.routerpage.ui.theme.VioletTheme

// --------------------------------------------------------------------------- Shared Settings Chrome

@Composable
internal fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = RouterPageTheme.palette
    val toolbarBg = if (RouterPageTheme.isLowRam) palette.dialog else palette.toolbar

    BoardGlassCanvas(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: height 56dp, gap 4dp, padding-inline: 4dp 12dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(toolbarBg)
                    .padding(start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.BackChevron,
                        contentDescription = stringResource(R.string.rp_b_back),
                        tint = palette.fg,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = title,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                        letterSpacing = (-0.02).em,
                        color = palette.fg,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = palette.glassLine)

            // Body: padding 14dp 12dp, gap 12dp
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

// --------------------------------------------------------------------------- 1. Settings Overview

enum class SettingsSection {
    General,
    Appearance,
    Security,
    SavedSignIns,
    MyRouters,
    About,
}

@Immutable
data class SettingsOverviewState(
    val savedSignInsCount: Int = 2,
    val savedRoutersCount: Int = 6,
)

/**
 * Settings single-column root screen matching `Settings.dc.html` (screen A) 1:1.
 */
@Composable
fun SettingsScreen(
    state: SettingsOverviewState,
    onBack: () -> Unit,
    onSelectSection: (SettingsSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val items = listOf(
        Triple(
            SettingsSection.General,
            BoardIcons.Gear20,
            stringResource(R.string.rp_b_settings_general) to stringResource(R.string.rp_b_settings_general_sub),
        ),
        Triple(
            SettingsSection.Appearance,
            BoardIcons.LookHalf,
            stringResource(R.string.rp_b_settings_appearance) to stringResource(R.string.rp_b_settings_appearance_sub),
        ),
        Triple(
            SettingsSection.Security,
            BoardIcons.Shield20,
            stringResource(R.string.rp_b_settings_security) to stringResource(R.string.rp_b_settings_security_sub),
        ),
        Triple(
            SettingsSection.SavedSignIns,
            BoardIcons.Key,
            stringResource(R.string.rp_b_settings_signins) to stringResource(
                R.string.rp_b_settings_signins_sub,
                state.savedSignInsCount,
            ),
        ),
        Triple(
            SettingsSection.MyRouters,
            ImageVector.vectorResource(RpIcons.Router),
            stringResource(R.string.rp_b_settings_my_routers) to stringResource(
                R.string.rp_b_settings_my_routers_sub,
                state.savedRoutersCount,
            ),
        ),
        Triple(
            SettingsSection.About,
            BoardIcons.Info,
            stringResource(R.string.rp_b_settings_about) to stringResource(R.string.rp_b_settings_about_sub),
        ),
    )

    SettingsScaffold(
        title = stringResource(R.string.rp_b_settings_title),
        onBack = onBack,
        modifier = modifier,
    ) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                items.forEachIndexed { idx, (section, icon, texts) ->
                    if (idx > 0) {
                        HorizontalDivider(thickness = 1.dp, color = palette.divider)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clickable(role = Role.Button) { onSelectSection(section) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.soft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = texts.first,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    color = palette.fg,
                                ),
                            )
                            Text(
                                text = texts.second,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 12.sp,
                                    color = palette.muted,
                                ),
                            )
                        }
                        Icon(
                            imageVector = BoardIcons.ChevronRight,
                            contentDescription = null,
                            tint = palette.muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- 2. Appearance

@Immutable
data class AppearanceSettingsState(
    val mode: ThemeMode = ThemeMode.System,
    val theme: ThemeOption = ThemeOption.Sky,
    val selectedHero: RouterArtId = RouterArtId.Rezus,
    val heroChoices: List<RouterArtId> = DefaultHeroChoices,
) {
    companion object {
        /** A row of the two 3D models, then the owner's seven catalog pictures: a 3 x 3 grid. */
        val DefaultHeroChoices = listOf(
            RouterArtId.Rezus,
            RouterArtId.We,
            RouterArtId.White2c,
            RouterArtId.Black3c,
            RouterArtId.Graphite3,
            RouterArtId.Slate2,
            RouterArtId.Front2,
            RouterArtId.Icon1,
            RouterArtId.SetA3,
        )
    }
}

/**
 * Appearance settings screen matching `Settings.dc.html` (screen B) 1:1.
 */
@Composable
fun AppearanceSettingsScreen(
    state: AppearanceSettingsState,
    onBack: () -> Unit,
    onSelectMode: (ThemeMode) -> Unit,
    onSelectTheme: (ThemeOption) -> Unit,
    onSelectHero: (RouterArtId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette

    SettingsScaffold(
        title = stringResource(R.string.rp_b_settings_appearance),
        onBack = onBack,
        modifier = modifier,
    ) {
        // Card 1: Mode + Theme
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.rp_b_appearance_mode),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = palette.fg,
                    ),
                )

                // Segmented mode radio group (padding: 4dp, radius: 14dp, field bg, 1dp glassLine)
                val segShape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(segShape)
                        .background(palette.field)
                        .border(1.dp, palette.glassLine, segShape)
                        .padding(4.dp),
                ) {
                    val modeItems = listOf(
                        ThemeMode.Light to stringResource(R.string.rp_b_appearance_mode_light),
                        ThemeMode.Dark to stringResource(R.string.rp_b_appearance_mode_dark),
                        ThemeMode.System to stringResource(R.string.rp_b_appearance_mode_system),
                    )
                    modeItems.forEach { (mode, label) ->
                        val on = state.mode == mode
                        val pillShape = RoundedCornerShape(11.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .semantics { selected = on }
                                .clip(pillShape)
                                .background(if (on) palette.accent else Color.Transparent)
                                .clickable(role = Role.RadioButton) { onSelectMode(mode) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                                    fontSize = 13.5.sp,
                                    color = if (on) palette.onAccent else palette.fg,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.rp_b_appearance_theme),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = palette.fg,
                    ),
                    modifier = Modifier.padding(top = 4.dp),
                )

                // 3 theme swatch tiles (gap: 8dp, height: 74dp, radius: 14dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppearanceThemeTile(
                        label = stringResource(R.string.rp_b_appearance_theme_sky_graphite),
                        c1 = SkyTheme.light.accent,
                        c2 = SkyTheme.dark.bg,
                        selected = state.theme == ThemeOption.Sky,
                        onClick = { onSelectTheme(ThemeOption.Sky) },
                        modifier = Modifier.weight(1f),
                    )
                    AppearanceThemeTile(
                        label = stringResource(R.string.rp_b_appearance_theme_sky_midnight),
                        c1 = MidnightTheme.light.accent,
                        c2 = MidnightTheme.dark.bg,
                        selected = state.theme == ThemeOption.Midnight,
                        onClick = { onSelectTheme(ThemeOption.Midnight) },
                        modifier = Modifier.weight(1f),
                    )
                    AppearanceThemeTile(
                        label = stringResource(R.string.rp_b_appearance_theme_violet),
                        c1 = VioletTheme.light.accent,
                        c2 = VioletTheme.dark.bg,
                        selected = state.theme == ThemeOption.Violet,
                        onClick = { onSelectTheme(ThemeOption.Violet) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Card 2: Start page router picker
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.rp_b_appearance_hero),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = palette.fg,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.rp_b_appearance_hero_sub),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            color = palette.muted,
                        ),
                    )
                }

                // 3 columns (gap: 8dp, tile height: 92dp, radius: 14dp), titles under the pictures; the 3D
                // models get their own row, the pictures start a new one
                val (models, pictures) = state.heroChoices.partition { it.is3dHero }
                val rows = models.chunked(3) + pictures.chunked(3)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { art ->
                                val isSelected = art == state.selectedHero
                                val tileShape = RoundedCornerShape(14.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(92.dp)
                                        .semantics {
                                            contentDescription = art.id
                                            selected = isSelected
                                        }
                                        .clip(tileShape)
                                        .background(palette.chip)
                                        .border(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) palette.accent else palette.glassLine,
                                            shape = tileShape,
                                        )
                                        .clickable(role = Role.Button) { onSelectHero(art) }
                                        .padding(horizontal = 3.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .padding(horizontal = 3.dp),
                                    ) {
                                        Image(
                                            painter = painterResource(art.drawableRes),
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        if (art.is3dHero) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.soft)
                                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.rp_b_appearance_3d_badge),
                                                    style = TextStyle(
                                                        fontFamily = PlusJakartaSans,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 9.5.sp,
                                                        color = palette.accent,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                    // one line: the longest titles are set a little smaller to fit
                                    Text(
                                        text = art.title,
                                        style = TextStyle(
                                            fontFamily = PlusJakartaSans,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.muted,
                                            textAlign = TextAlign.Center,
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 10.5.sp, stepSize = 0.25.sp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Box(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.rp_b_appearance_low_ram_note),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 11.5.sp,
                        color = palette.muted,
                    ),
                )
            }
        }
    }
}

@Composable
private fun AppearanceThemeTile(
    label: String,
    c1: Color,
    c2: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(14.dp)

    Column(
        modifier = modifier
            .height(74.dp)
            .semantics { this.selected = selected }
            .clip(shape)
            .background(palette.chip)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.accent else palette.glassLine,
                shape = shape,
            )
            .clickable(role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
    ) {
        // Dual 22dp circles with 2dp #FFFFFF border, second overlapped -8dp
        Box(modifier = Modifier.size(width = 36.dp, height = 22.dp)) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .align(Alignment.CenterStart)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(c1),
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = 14.dp)
                    .clip(CircleShape)
                    .background(Color.White)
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
                fontSize = 12.sp,
                color = palette.fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// --------------------------------------------------------------------------- 3. Security

@Immutable
data class SavedSignInItem(
    val id: String,
    val routerName: String,
    val ip: String,
    val username: String,
    val art: RouterArtId,
)

@Immutable
data class SecuritySettingsState(
    val allowLegacyTls: Boolean = true,
    val acceptOldCertificates: Boolean = true,
    val askBeforeSavedSignIn: Boolean = false,
    val blockPublicAddresses: Boolean = true,
    val savedSignIns: List<SavedSignInItem> = DefaultSavedSignIns,
) {
    companion object {
        val DefaultSavedSignIns = listOf(
            SavedSignInItem(
                id = "home",
                routerName = "Home router",
                ip = "192.168.1.250",
                username = "admin",
                art = RouterArtId.White2c,
            ),
            SavedSignInItem(
                id = "office",
                routerName = "Office router",
                ip = "10.0.0.1",
                username = "admin",
                art = RouterArtId.Slate2,
            ),
        )
    }
}

/**
 * Security for old routers + Saved sign-ins screen matching `Settings.dc.html` (screen C) 1:1.
 */
@Composable
fun SecuritySettingsScreen(
    state: SecuritySettingsState,
    onBack: () -> Unit,
    onAllowLegacyTlsChange: (Boolean) -> Unit,
    onAcceptOldCertificatesChange: (Boolean) -> Unit,
    onAskBeforeSavedSignInChange: (Boolean) -> Unit,
    onBlockPublicAddressesChange: (Boolean) -> Unit,
    onForgetSignIn: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette

    SettingsScaffold(
        title = stringResource(R.string.rp_b_settings_security),
        onBack = onBack,
        modifier = modifier,
    ) {
        // Card 1: 4 security toggles
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.rp_b_settings_security),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = palette.fg,
                    ),
                )
                Text(
                    text = stringResource(R.string.rp_b_security_sub),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.sp,
                        lineHeight = 17.4.sp,
                        color = palette.muted,
                    ),
                    modifier = Modifier.padding(top = 3.dp),
                )

                SecurityToggleRow(
                    title = stringResource(R.string.rp_b_security_legacy_tls_t),
                    description = stringResource(R.string.rp_b_security_legacy_tls_x),
                    checked = state.allowLegacyTls,
                    onCheckedChange = onAllowLegacyTlsChange,
                )
                SecurityToggleRow(
                    title = stringResource(R.string.rp_b_security_old_certs_t),
                    description = stringResource(R.string.rp_b_security_old_certs_x),
                    checked = state.acceptOldCertificates,
                    onCheckedChange = onAcceptOldCertificatesChange,
                )
                SecurityToggleRow(
                    title = stringResource(R.string.rp_b_security_ask_signin_t),
                    description = stringResource(R.string.rp_b_security_ask_signin_x),
                    checked = state.askBeforeSavedSignIn,
                    onCheckedChange = onAskBeforeSavedSignInChange,
                )
                SecurityToggleRow(
                    title = stringResource(R.string.rp_b_security_block_public_t),
                    description = stringResource(R.string.rp_b_security_block_public_x),
                    checked = state.blockPublicAddresses,
                    onCheckedChange = onBlockPublicAddressesChange,
                )
            }
        }

        // Card 2: Saved sign-ins
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.rp_b_settings_signins),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = palette.fg,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_encrypted),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 11.5.sp,
                            color = palette.muted,
                        ),
                    )
                }

                state.savedSignIns.forEach { item ->
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 10.dp),
                        thickness = 1.dp,
                        color = palette.divider,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(item.art.drawableRes),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(34.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.routerName,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    color = palette.fg,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.ip} · ${item.username}",
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 12.sp,
                                    color = palette.muted,
                                    textDirection = TextDirection.Ltr,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val btnShape = RoundedCornerShape(11.dp)
                        Box(
                            modifier = Modifier
                                .height(40.dp)
                                .clip(btnShape)
                                .border(1.dp, palette.glassLine, btnShape)
                                .clickable(role = Role.Button) { onForgetSignIn(item.id) }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.rp_b_security_forget),
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = palette.bad,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = RouterPageTheme.palette
    HorizontalDivider(
        modifier = Modifier.padding(top = 10.dp),
        thickness = 1.dp,
        color = palette.divider,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 11.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = palette.fg,
                ),
            )
            Text(
                text = description,
                style = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    lineHeight = 16.8.sp,
                    color = palette.muted,
                ),
            )
        }
        BoardSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            contentDescriptionLabel = title,
        )
    }
}

// --------------------------------------------------------------------------- 4. About

enum class AboutLinkAction {
    HelpAndFeedback,
    ShowWelcomeTour,
    Privacy,
    OpenSourceLicences,
}

@Immutable
data class AboutScreenState(
    val versionLine: String = "Android 1.0.0 (100) · WebView 140",
)

/**
 * About screen matching `Settings.dc.html` (screen D) 1:1.
 */
@Composable
fun AboutScreen(
    state: AboutScreenState,
    onBack: () -> Unit,
    onLinkClick: (AboutLinkAction) -> Unit,
    onAuthorLink: (AuthorLink) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette

    SettingsScaffold(
        title = stringResource(R.string.rp_b_settings_about),
        onBack = onBack,
        modifier = modifier,
    ) {
        // Card 1: App identity (padding: 24dp 16dp 18dp, gap: 6dp)
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val badgeShape = RoundedCornerShape(22.dp)
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .shadow(
                            elevation = 10.dp,
                            shape = badgeShape,
                            clip = false,
                            ambientColor = palette.cardShadow,
                            spotColor = palette.cardShadow,
                        )
                        .clip(badgeShape)
                        .background(Color(0xFFDCEFFB)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.RouterApp,
                        contentDescription = null,
                        tint = Color(0xFF0A7CC2),
                        modifier = Modifier.size(46.dp),
                    )
                }

                Text(
                    text = stringResource(R.string.app_name),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp,
                        letterSpacing = (-0.02).em,
                        color = palette.fg,
                    ),
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = state.versionLine,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = palette.muted,
                        textDirection = TextDirection.Ltr,
                    ),
                )
                Text(
                    text = stringResource(R.string.rp_b_about_tagline),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.sp,
                        lineHeight = 19.5.sp,
                        color = palette.muted,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        AuthorCard(onAuthorLink)

        // Links (padding: 4dp 6dp, rows height 52dp)
        val links: List<Triple<AboutLinkAction, ImageVector, String>> = listOf(
            Triple(AboutLinkAction.HelpAndFeedback, BoardIcons.Help, stringResource(R.string.rp_b_about_help)),
            Triple(AboutLinkAction.ShowWelcomeTour, BoardIcons.Star, stringResource(R.string.rp_b_about_tour)),
            Triple(AboutLinkAction.Privacy, BoardIcons.Lock, stringResource(R.string.rp_b_about_privacy)),
            Triple(AboutLinkAction.OpenSourceLicences, BoardIcons.Doc, stringResource(R.string.rp_b_about_licences)),
        )
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            blurRadius = 30.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                links.forEachIndexed { idx, (action, icon, label) ->
                    if (idx > 0) {
                        HorizontalDivider(thickness = 1.dp, color = palette.divider)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clickable(role = Role.Button) { onLinkClick(action) }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = label,
                            style = TextStyle(
                                fontFamily = PlusJakartaSans,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = palette.fg,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = BoardIcons.ChevronRight,
                            contentDescription = null,
                            tint = palette.muted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- Previews

@Preview(name = "Settings Overview Light", widthDp = 360, heightDp = 800)
@Composable
private fun SettingsOverviewLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        SettingsScreen(
            state = SettingsOverviewState(),
            onBack = {},
            onSelectSection = {},
        )
    }
}

@Preview(name = "Settings Appearance Dark", widthDp = 360, heightDp = 800)
@Composable
private fun SettingsAppearanceDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        AppearanceSettingsScreen(
            state = AppearanceSettingsState(),
            onBack = {},
            onSelectMode = {},
            onSelectTheme = {},
            onSelectHero = {},
        )
    }
}

@Preview(name = "Settings Security Light", widthDp = 360, heightDp = 800)
@Composable
private fun SettingsSecurityLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        SecuritySettingsScreen(
            state = SecuritySettingsState(),
            onBack = {},
            onAllowLegacyTlsChange = {},
            onAcceptOldCertificatesChange = {},
            onAskBeforeSavedSignInChange = {},
            onBlockPublicAddressesChange = {},
            onForgetSignIn = {},
        )
    }
}

@Preview(name = "Settings About Dark", widthDp = 360, heightDp = 800)
@Composable
private fun SettingsAboutDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        AboutScreen(
            state = AboutScreenState(),
            onBack = {},
            onLinkClick = {},
            onAuthorLink = {},
        )
    }
}
