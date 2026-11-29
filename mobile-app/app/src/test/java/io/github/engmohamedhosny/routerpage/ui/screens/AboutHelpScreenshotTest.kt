package io.github.engmohamedhosny.routerpage.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.session.ExternalLinks
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutLinkAction
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutScreenState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AuthorLink
import io.github.engmohamedhosny.routerpage.ui.screens.settings.GeneralSettingsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.HelpScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.LicencesScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.PrivacyScreen
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The General, Help, Privacy and Licences pages, and what their buttons and About's do. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class AboutHelpScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshotDir: File
        get() = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")

    private fun capture(name: String, mode: ThemeMode, height: Dp = 800.dp, content: @Composable () -> Unit) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = height)) { content() }
            }
        }
        composeRule.waitForIdle()
        val target = File(snapshotDir, "$name.png")
        target.parentFile?.mkdirs()
        composeRule.onRoot().captureRoboImage(
            filePath = target.absolutePath,
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
            ),
        )
    }

    private fun general(mode: ThemeMode, name: String) = capture(name, mode) {
        GeneralSettingsScreen(onBack = {}, onShowTour = {}, checkUpdates = true, onCheckUpdatesChange = {})
    }

    // the long pages are captured whole
    private fun help(mode: ThemeMode, name: String) = capture(name, mode, 1500.dp) {
        HelpScreen(onBack = {}, onCopyReport = {}, onAuthorLink = {}, onShowTour = {})
    }

    private fun privacy(mode: ThemeMode, name: String) = capture(name, mode) { PrivacyScreen(onBack = {}) }

    private fun licences(mode: ThemeMode, name: String) = capture(name, mode, 1500.dp) { LicencesScreen(onBack = {}) }

    @Test
    fun general_light() = general(ThemeMode.Light, "settings_general_light")

    @Test
    fun general_dark() = general(ThemeMode.Dark, "settings_general_dark")

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun help_light() = help(ThemeMode.Light, "help_light")

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun help_dark() = help(ThemeMode.Dark, "help_dark")

    @Test
    fun privacy_light() = privacy(ThemeMode.Light, "privacy_light")

    @Test
    fun privacy_dark() = privacy(ThemeMode.Dark, "privacy_dark")

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun licences_light() = licences(ThemeMode.Light, "licences_light")

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun licences_dark() = licences(ThemeMode.Dark, "licences_dark")

    @Test
    fun about_buttons_and_rows_report_what_was_tapped() {
        val tapped = mutableListOf<Any>()
        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
                AboutScreen(
                    state = AboutScreenState(),
                    onBack = {},
                    onLinkClick = { tapped += it },
                    onAuthorLink = { tapped += it },
                )
            }
        }
        for (label in listOf("GitHub", "LinkedIn", "Privacy", "Open-source licences", "Check for updates")) {
            composeRule.onNodeWithText(label).performScrollTo().performClick()
        }
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                AuthorLink.GitHub,
                AuthorLink.LinkedIn,
                AboutLinkAction.Privacy,
                AboutLinkAction.OpenSourceLicences,
                AboutLinkAction.CheckForUpdates,
            ),
            tapped,
        )
    }

    @Test
    fun general_switch_reports_the_new_value() {
        val changes = mutableListOf<Boolean>()
        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
                GeneralSettingsScreen(onBack = {}, onShowTour = {}, checkUpdates = true, onCheckUpdatesChange = { changes += it })
            }
        }
        composeRule.onNodeWithContentDescription("Check for updates").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), changes)
    }

    @Test
    fun help_buttons_copy_the_report_show_the_tour_and_name_the_author_page() {
        val tapped = mutableListOf<Any>()
        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
                HelpScreen(
                    onBack = {},
                    onCopyReport = { tapped += "copy" },
                    onAuthorLink = { tapped += it },
                    onShowTour = { tapped += "tour" },
                )
            }
        }
        for (label in listOf("Copy report", "GitHub", "LinkedIn", "Show the welcome tour")) {
            composeRule.onNodeWithText(label).performScrollTo().performClick()
        }
        composeRule.waitForIdle()
        assertEquals(listOf("copy", AuthorLink.GitHub, AuthorLink.LinkedIn, "tour"), tapped)
    }

    @Test
    fun about_author_links_leave_for_the_browser_with_a_view_intent() {
        val started = mutableListOf<Intent>()
        AuthorLink.entries.forEach { link ->
            ExternalLinks.open(Uri.parse(link.url)) { started.add(it) }
        }
        assertEquals(listOf(Intent.ACTION_VIEW, Intent.ACTION_VIEW), started.map { it.action })
        assertEquals(
            listOf("https://github.com/Eng-MohamedHosny", "https://www.linkedin.com/in/eng-mohamedhosny"),
            started.map { it.dataString },
        )
    }
}
