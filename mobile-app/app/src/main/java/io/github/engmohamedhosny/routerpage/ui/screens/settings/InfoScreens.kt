package io.github.engmohamedhosny.routerpage.ui.screens.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.GlassSurface
import io.github.engmohamedhosny.routerpage.ui.components.PrimaryButton
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSwitch
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** The author's pages, the same two as on the desktop. They open in the system browser. */
enum class AuthorLink(val url: String) {
    GitHub("https://github.com/Eng-MohamedHosny"),
    LinkedIn("https://www.linkedin.com/in/eng-mohamedhosny"),
}

/** One shipped work and its licence. Names, notices and addresses are never translated. */
data class Licence(val name: String, val notice: String, val licence: String, val link: String)

/** What the APK ships that others made. Test-only libraries are not listed. */
val ShippedLicences: List<Licence> = listOf(
    Licence(
        "AndroidX and Jetpack Compose",
        "© The Android Open Source Project",
        "Apache License 2.0",
        "developer.android.com/jetpack",
    ),
    Licence(
        "Kotlin and kotlinx.coroutines",
        "© JetBrains s.r.o. and contributors",
        "Apache License 2.0",
        "github.com/Kotlin",
    ),
    Licence(
        "Bouncy Castle",
        "© The Legion of the Bouncy Castle Inc.",
        "Bouncy Castle Licence (MIT-style)",
        "bouncycastle.org",
    ),
    Licence("three.js", "© Three.js Authors", "MIT License", "threejs.org"),
    Licence(
        "Plus Jakarta Sans (font)",
        "© The Plus Jakarta Sans Project Authors",
        "SIL Open Font License 1.1",
        "github.com/tokotype/PlusJakartaSans",
    ),
    // the credits written inside assets/r3d/router.glb and we.glb (their `asset.extras`)
    Licence(
        "“ROUTER” (3D model)",
        "by ReZuSZverus, on Sketchfab",
        "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        "sketchfab.com/3d-models/router-0f07b43af2ec4d60ad94115da8d21c42",
    ),
    Licence(
        "“Router We” (3D model)",
        "by AmrTi70, on Sketchfab",
        "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        "sketchfab.com/3d-models/router-we-71162989fba549eea055d74398d12b62",
    ),
)

// --------------------------------------------------------------------------- Shared pieces

@Composable
private fun InfoCard(
    @StringRes title: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        blurRadius = 30.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (title != null) {
                Text(
                    text = stringResource(title),
                    style = rpStyle(15f, ExtraBold, RouterPageTheme.palette.fg),
                    modifier = Modifier.semantics { heading() },
                )
            }
            content()
        }
    }
}

@Composable
private fun BodyText(@StringRes text: Int) {
    Text(stringResource(text), style = rpStyle(13f, color = RouterPageTheme.palette.muted, line = 1.45f))
}

@Composable
private fun Point(@StringRes title: Int, @StringRes text: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(title), style = rpStyle(13.5f, Bold, RouterPageTheme.palette.fg))
        BodyText(text)
    }
}

/** The two author buttons, side by side. */
@Composable
private fun AuthorButtons(onAuthorLink: (AuthorLink) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AuthorButton(AuthorLink.GitHub, R.string.info_github, R.drawable.ic_rp_github, onAuthorLink)
        AuthorButton(AuthorLink.LinkedIn, R.string.info_linkedin, R.drawable.ic_rp_linkedin, onAuthorLink)
    }
}

/** The desktop's `.author-link` (soft fill, divider line), at a phone's touch height. */
@Composable
private fun RowScope.AuthorButton(
    link: AuthorLink,
    @StringRes label: Int,
    @DrawableRes icon: Int,
    onClick: (AuthorLink) -> Unit,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(palette.soft)
            .border(1.dp, palette.divider, shape)
            .clickable(role = Role.Button) { onClick(link) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = palette.fg, modifier = Modifier.size(16.dp))
        Text(stringResource(label), style = rpStyle(14f, SemiBold, palette.fg), maxLines = 1)
    }
}

/** Who made the app: the desktop's author card, on About. */
@Composable
internal fun AuthorCard(onAuthorLink: (AuthorLink) -> Unit) {
    val palette = RouterPageTheme.palette
    InfoCard {
        // the owner's choice (B): the photo on top, large, the name centred under it
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.author),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(128.dp)
                    .border(1.dp, palette.divider, CircleShape)
                    .padding(1.dp)
                    .border(3.dp, palette.soft, CircleShape)
                    .padding(3.dp)
                    .clip(CircleShape),
            )
            Text(
                text = stringResource(R.string.info_created_by),
                style = rpStyle(15f, Bold, palette.fg, line = 1.35f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        AuthorButtons(onAuthorLink)
    }
}

/** A tappable row in a card of its own: icon tile, title, one line under it. */
@Composable
private fun TourRow(onShowTour: () -> Unit) {
    val palette = RouterPageTheme.palette
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        blurRadius = 30.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(role = Role.Button, onClick = onShowTour)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(BoardIcons.Star, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.rp_b_about_tour), style = rpStyle(14.5f, Bold, palette.fg))
                Text(stringResource(R.string.info_general_tour_sub), style = rpStyle(12f, color = palette.muted))
            }
            Icon(
                BoardIcons.ChevronRight,
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// --------------------------------------------------------------------------- General

/** Only what the app really has under "General": the update notifier's switch and the welcome tour. */
@Composable
fun GeneralSettingsScreen(
    onBack: () -> Unit,
    onShowTour: () -> Unit,
    checkUpdates: Boolean,
    onCheckUpdatesChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsScaffold(stringResource(R.string.rp_b_settings_general), onBack, modifier) {
        SwitchCard(R.string.update_check_title, R.string.update_check_sub, checkUpdates, onCheckUpdatesChange)
        TourRow(onShowTour)
    }
}

/** A switch in a card of its own: title, one line under it. */
@Composable
private fun SwitchCard(
    @StringRes title: Int,
    @StringRes text: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = RouterPageTheme.palette
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        blurRadius = 30.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(title), style = rpStyle(14.5f, Bold, palette.fg))
                Text(stringResource(text), style = rpStyle(12f, color = palette.muted, line = 1.4f))
            }
            BoardSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                contentDescriptionLabel = stringResource(title),
            )
        }
    }
}

// --------------------------------------------------------------------------- Help and feedback

@Composable
fun HelpScreen(
    onBack: () -> Unit,
    onCopyReport: () -> Unit,
    onAuthorLink: (AuthorLink) -> Unit,
    onShowTour: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsScaffold(stringResource(R.string.rp_b_about_help), onBack, modifier) {
        InfoCard(R.string.info_help_about_t) { BodyText(R.string.info_help_about_x) }
        InfoCard(R.string.info_help_open_t) {
            Point(R.string.info_help_open_ip_t, R.string.info_help_open_ip_x)
            Point(R.string.info_help_open_scan_t, R.string.info_help_open_scan_x)
            Point(R.string.info_help_open_saved_t, R.string.info_help_open_saved_x)
        }
        InfoCard(R.string.info_help_signin_t) {
            Point(R.string.info_help_signin_fill_t, R.string.info_help_signin_fill_x)
            Point(R.string.info_help_signin_vault_t, R.string.info_help_signin_vault_x)
        }
        InfoCard(R.string.info_help_errors_t) {
            Point(R.string.info_help_errors_reach_t, R.string.info_help_errors_reach_x)
            Point(R.string.info_help_errors_broken_t, R.string.info_help_errors_broken_x)
            Point(R.string.info_help_errors_cert_t, R.string.info_help_errors_cert_x)
        }
        InfoCard(R.string.info_help_feedback_t) {
            BodyText(R.string.info_help_feedback_x)
            PrimaryButton(
                text = stringResource(R.string.info_help_copy_report),
                onClick = onCopyReport,
                leadingIcon = R.drawable.ic_rp_copy,
                modifier = Modifier.fillMaxWidth(),
            )
            AuthorButtons(onAuthorLink)
        }
        TourRow(onShowTour)
    }
}

// --------------------------------------------------------------------------- Privacy

@Composable
fun PrivacyScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val sections = listOf(
        R.string.info_privacy_account_t to R.string.info_privacy_account_x,
        R.string.info_privacy_local_t to R.string.info_privacy_local_x,
        R.string.info_privacy_password_t to R.string.info_privacy_password_x,
        R.string.info_privacy_data_t to R.string.info_privacy_data_x,
        R.string.info_privacy_report_t to R.string.info_privacy_report_x,
        R.string.info_privacy_update_t to R.string.info_privacy_update_x,
    )
    SettingsScaffold(stringResource(R.string.rp_b_about_privacy), onBack, modifier) {
        sections.forEach { (title, text) -> InfoCard(title) { BodyText(text) } }
    }
}

// --------------------------------------------------------------------------- Open-source licences

@Composable
fun LicencesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val palette = RouterPageTheme.palette
    SettingsScaffold(stringResource(R.string.rp_b_about_licences), onBack, modifier) {
        InfoCard {
            BodyText(R.string.info_licences_intro)
            ShippedLicences.forEach { entry ->
                HorizontalDivider(thickness = 1.dp, color = palette.divider)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(entry.name, style = rpStyle(13.5f, Bold, palette.fg))
                    Text(entry.notice, style = rpStyle(12f, color = palette.muted))
                    Text(entry.licence, style = rpStyle(12f, color = palette.muted))
                    Text(entry.link, style = rpStyle(12f, color = palette.accent, ltr = true))
                }
            }
        }
    }
}
