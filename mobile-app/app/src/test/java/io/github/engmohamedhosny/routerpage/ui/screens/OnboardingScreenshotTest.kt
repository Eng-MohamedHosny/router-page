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
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingScreen
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingStep
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingUiState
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
class OnboardingScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshotDir: File
        get() = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")

    private fun capture(name: String, mode: ThemeMode, step: OnboardingStep) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                    OnboardingScreen(
                        state = OnboardingUiState(step = step),
                        onSkip = {},
                        onBack = {},
                        onNext = {},
                    )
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

    @Test fun onboarding_1_welcome_light() = capture("onboarding_1_welcome_light", ThemeMode.Light, OnboardingStep.Welcome)
    @Test fun onboarding_1_welcome_dark() = capture("onboarding_1_welcome_dark", ThemeMode.Dark, OnboardingStep.Welcome)

    @Test fun onboarding_2_why_light() = capture("onboarding_2_why_light", ThemeMode.Light, OnboardingStep.WhyBrowserSaysNo)
    @Test fun onboarding_2_why_dark() = capture("onboarding_2_why_dark", ThemeMode.Dark, OnboardingStep.WhyBrowserSaysNo)

    @Test fun onboarding_3_permission_light() = capture("onboarding_3_permission_light", ThemeMode.Light, OnboardingStep.LocalNetworkPermission)
    @Test fun onboarding_3_permission_dark() = capture("onboarding_3_permission_dark", ThemeMode.Dark, OnboardingStep.LocalNetworkPermission)

    @Test fun onboarding_4_find_light() = capture("onboarding_4_find_light", ThemeMode.Light, OnboardingStep.FindRouter)
    @Test fun onboarding_4_find_dark() = capture("onboarding_4_find_dark", ThemeMode.Dark, OnboardingStep.FindRouter)

    @Test fun onboarding_5_save_light() = capture("onboarding_5_save_light", ThemeMode.Light, OnboardingStep.SaveRouter)
    @Test fun onboarding_5_save_dark() = capture("onboarding_5_save_dark", ThemeMode.Dark, OnboardingStep.SaveRouter)

    @Test fun onboarding_6_done_light() = capture("onboarding_6_done_light", ThemeMode.Light, OnboardingStep.Done)
    @Test fun onboarding_6_done_dark() = capture("onboarding_6_done_dark", ThemeMode.Dark, OnboardingStep.Done)
}
