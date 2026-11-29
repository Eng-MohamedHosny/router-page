package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutScreenState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AppearanceSettingsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AppearanceSettingsState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SecuritySettingsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SecuritySettingsState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsOverviewState
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsScreen
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class SettingsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshotDir: File
        get() = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")

    private fun capture(name: String, mode: ThemeMode, content: @Composable () -> Unit) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                    content()
                }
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

    @Test
    fun settings_overview_light() = capture("settings_overview_light", ThemeMode.Light) {
        SettingsScreen(state = SettingsOverviewState(), onBack = {}, onSelectSection = {})
    }

    @Test
    fun settings_overview_dark() = capture("settings_overview_dark", ThemeMode.Dark) {
        SettingsScreen(state = SettingsOverviewState(), onBack = {}, onSelectSection = {})
    }

    @Test
    fun settings_appearance_light() = capture("settings_appearance_light", ThemeMode.Light) {
        AppearanceSettingsScreen(
            state = AppearanceSettingsState(),
            onBack = {},
            onSelectMode = {},
            onSelectTheme = {},
            onSelectHero = {},
        )
    }

    @Test
    fun settings_appearance_dark() = capture("settings_appearance_dark", ThemeMode.Dark) {
        AppearanceSettingsScreen(
            state = AppearanceSettingsState(),
            onBack = {},
            onSelectMode = {},
            onSelectTheme = {},
            onSelectHero = {},
        )
    }

    @Test
    fun settings_security_light() = capture("settings_security_light", ThemeMode.Light) {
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

    @Test
    fun settings_security_dark() = capture("settings_security_dark", ThemeMode.Dark) {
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

    @Test
    fun settings_about_light() = capture("settings_about_light", ThemeMode.Light) {
        AboutScreen(state = AboutScreenState(), onBack = {}, onLinkClick = {}, onAuthorLink = {})
    }

    @Test
    fun settings_about_dark() = capture("settings_about_dark", ThemeMode.Dark) {
        AboutScreen(state = AboutScreenState(), onBack = {}, onLinkClick = {}, onAuthorLink = {})
    }
}
