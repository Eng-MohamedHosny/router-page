package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.screens.settings.GeneralSettingsScreen
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.update.UpdateInfo
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The "Update available" dialog and its three answers. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class UpdatePromptScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val info = UpdateInfo(
        versionName = "0.2.0",
        versionCode = 9,
        notes = "- Opens more router models\n- Fixes the sign-in on slow routers",
        apkUrl = "https://example.invalid/RouterPage-0.2.0-android.apk",
        pageUrl = "https://example.invalid/release",
    )

    private fun show(mode: ThemeMode, tapped: MutableList<String> = mutableListOf()) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(Modifier.size(width = 360.dp, height = 800.dp)) {
                    GeneralSettingsScreen(onBack = {}, onShowTour = {}, checkUpdates = true, onCheckUpdatesChange = {})
                    Dialog(onDismiss = { tapped += "dismiss" }) {
                        UpdateCard(
                            info,
                            onDownload = { tapped += "download" },
                            onReleaseNotes = { tapped += "notes" },
                            onLater = { tapped += "later" },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) {
        val dir = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")
        composeRule.onRoot().captureRoboImage(
            filePath = File(dir, "$name.png").absolutePath,
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
            ),
        )
    }

    @Test
    fun update_light() {
        show(ThemeMode.Light)
        capture("update_prompt_light")
    }

    @Test
    fun update_dark() {
        show(ThemeMode.Dark)
        capture("update_prompt_dark")
    }

    @Test
    fun each_answer_reports_itself() {
        val tapped = mutableListOf<String>()
        show(ThemeMode.Light, tapped)
        composeRule.onNodeWithText("Update available: v0.2.0").assertExists()
        for (label in listOf("Download", "Release notes", "Later")) composeRule.onNodeWithText(label).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("download", "notes", "later"), tapped)
    }
}
