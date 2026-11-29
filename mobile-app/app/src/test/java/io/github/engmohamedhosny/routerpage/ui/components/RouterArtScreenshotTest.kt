package io.github.engmohamedhosny.routerpage.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.theme.LocalRpLowRam
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every picture and the picker, light and dark, with the lights held at one moment.
 * PNGs: `app/src/test/snapshots/router_art/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1100dp-xhdpi")
class RouterArtScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun shot(name: String, mode: ThemeMode, seconds: Float?, content: @Composable () -> Unit) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                CompositionLocalProvider(LocalRouterArtSeconds provides seconds) {
                    Column(
                        Modifier
                            .testTag("shot")
                            .width(360.dp)
                            .background(RouterPageTheme.palette.bg)
                            .padding(8.dp),
                    ) { content() }
                }
            }
        }
        composeRule.waitForIdle()
        val target = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots", "router_art/$name.png")
        target.parentFile?.mkdirs()
        composeRule.onNodeWithTag("shot").captureRoboImage(
            filePath = target.absolutePath,
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
            ),
        )
    }

    @Composable
    private fun Gallery() {
        RouterImage.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { RouterArt(it, Modifier.size(112.dp, 104.dp)) }
            }
        }
    }

    @Composable
    private fun Large() {
        listOf(RouterImage.White2c, RouterImage.Gaming4, RouterImage.Icon1, RouterImage.SvgFront).forEach {
            RouterArt(it, Modifier.size(344.dp, 260.dp))
        }
    }

    @Composable
    private fun Picker() {
        var selected by remember { mutableStateOf(RouterImage.White2c) }
        RouterArtPicker(
            selected = selected,
            onSelect = { selected = it },
            tileSize = 56.dp,
            tileRadius = 14.dp,
            tileBackground = chipFill(),
            label = { "Icon $it" },
        )
    }

    // 3.3 s: a boot row all lit, a chase and the traffic lights part way
    @Test fun gallery_light() = shot("gallery_light", ThemeMode.Light, 3.3f) { Gallery() }
    @Test fun gallery_dark() = shot("gallery_dark", ThemeMode.Dark, 3.3f) { Gallery() }

    /** What low-RAM phones and a system with animations off show. */
    @Test fun gallery_still_light() = shot("gallery_still_light", ThemeMode.Light, null) {
        CompositionLocalProvider(LocalRpLowRam provides true) { Gallery() }
    }

    /** Animations off in the system settings: the same still picture, whatever the time. */
    @Test
    fun animationsOffHoldsTheLightsStill() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        shot("gallery_still_light", ThemeMode.Light, 3.3f) { Gallery() }
    }

    /** 0.9 s: the boot row part way on. */
    @Test fun large_booting_dark() = shot("large_booting_dark", ThemeMode.Dark, 0.9f) { Large() }
    @Test fun large_light() = shot("large_light", ThemeMode.Light, 3.3f) { Large() }

    @Test fun picker_light() = shot("picker_light", ThemeMode.Light, 3.3f) { Picker() }
    @Test fun picker_dark() = shot("picker_dark", ThemeMode.Dark, 3.3f) { Picker() }

    @Test
    fun thePickerReachesEveryPictureAndSelectsIt() {
        var chosen = RouterImage.White2c
        composeRule.setContent {
            RouterPageTheme(isLowRamOverride = false) {
                var selected by remember { mutableStateOf(chosen) }
                RouterArtPicker(
                    selected = selected,
                    onSelect = {
                        selected = it
                        chosen = it
                    },
                    tileSize = 56.dp,
                    tileRadius = 14.dp,
                    tileBackground = chipFill(),
                    label = { "Icon $it" },
                    modifier = Modifier.width(320.dp),
                )
            }
        }
        val rows = composeRule.onAllNodes(hasScrollToNodeAction())
        RouterImage.entries.forEach { image ->
            rows[image.group.ordinal].performScrollToNode(hasTestTag(routerArtTileTag(image)))
            composeRule.onNodeWithTag(routerArtTileTag(image)).assertIsDisplayed().performClick().assertIsSelected()
            assertEquals(image, chosen)
        }
    }

    /** The running path (no fixed time) composes and draws for every picture. */
    @Test
    fun everyPictureDrawsWhileRunning() {
        composeRule.setContent {
            RouterPageTheme(isLowRamOverride = false) { Column(Modifier.width(360.dp)) { Gallery() } }
        }
        composeRule.waitForIdle()
    }
}
