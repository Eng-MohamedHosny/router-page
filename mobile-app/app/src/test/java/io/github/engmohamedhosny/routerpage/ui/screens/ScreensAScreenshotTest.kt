package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.LocalTabCountVariant
import io.github.engmohamedhosny.routerpage.ui.components.TabCountVariant
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptScreen
import io.github.engmohamedhosny.routerpage.ui.screens.loading.ToastStack
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RoutersCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RoutersScreen
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashConcept
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashFrame
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartScreen
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewScreen
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every part-A screen and state at the boards' 360x800, light (Sky) and dark (Graphite).
 * PNGs: `app/src/test/snapshots/screens_a/`. Record with
 * `./gradlew testDebugUnitTest --tests '*ScreensA*' -Droborazzi.test.record=true`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class ScreensAScreenshotTest(private val mode: ThemeMode) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun modes(): List<Array<Any>> = listOf(arrayOf(ThemeMode.Light), arrayOf(ThemeMode.Dark))
    }

    @get:Rule
    val composeRule = createComposeRule()

    private fun shot(
        name: String,
        width: Int = 360,
        height: Int = 800,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(Modifier.requiredSize(width.dp, height.dp)) { content() }
            }
        }
        composeRule.waitForIdle()
        val dir = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots", "screens_a")
        dir.mkdirs()
        composeRule.onRoot().captureRoboImage(
            filePath = File(dir, "${name}_${mode.name.lowercase()}.png").absolutePath,
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
            ),
        )
    }

    // ------------------------------------------------------------------ M3 start page and router view

    @Test
    fun start() = shot("m3_start") { StartScreen(Samples.start, StartCallbacks()) }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun startSmall() = shot("m3_start_320x640", 320, 640) { StartScreen(Samples.start, StartCallbacks()) }

    @Test
    fun routerView() = shot("m3_router_view") {
        RouterViewScreen(Samples.routerView, RouterViewCallbacks()) { HuaweiPage() }
    }

    @Test
    fun routerViewScrolled() = shot("m3_router_view_scrolled") {
        RouterViewScreen(Samples.routerViewScrolled, RouterViewCallbacks()) { HuaweiPage() }
    }

    // ------------------------------------------------------------------ M3b tab count

    @Test
    fun tabCountVariants() = shot("m3b_tab_count", height = 232) {
        Column(Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            val bar = TopBarState(AddressPillContent.Start, tabCount = 3, showBack = false)
            TabCountVariant.entries.forEach { variant ->
                CompositionLocalProvider(LocalTabCountVariant provides variant) {
                    BrowserTopBar(bar, TopBarCallbacks())
                }
            }
            BrowserTopBar(bar.copy(tabCount = 120), TopBarCallbacks())
        }
    }

    // ------------------------------------------------------------------ M4 tabs

    @Test
    fun tabs() = shot("m4_tabs") { TabsScreen(Samples.tabs, TabsCallbacks()) }

    @Test
    fun tabsAtLimit() = shot("m4_tabs_limit") { TabsScreen(Samples.tabsFull, TabsCallbacks()) }

    @Test
    fun tabReloaded() = shot("m4_tab_reloaded") {
        RouterViewScreen(Samples.reloaded, RouterViewCallbacks()) { AccessPointPage() }
    }

    // ------------------------------------------------------------------ M5 my routers

    @Test
    fun routers() = shot("m5_routers") { RoutersScreen(Samples.routers, RoutersCallbacks()) }

    @Test
    fun routerMenu() = shot("m5_router_menu") { RoutersScreen(Samples.routersMenu, RoutersCallbacks()) }

    @Test
    fun routerSearch() = shot("m5_router_search") { RoutersScreen(Samples.routersSearch, RoutersCallbacks()) }

    // ------------------------------------------------------------------ M6 add / edit

    @Test
    fun addRouter() = shot("m6_add") { AddEditScreen(Samples.add, AddEditCallbacks()) }

    @Test
    fun editRouter() = shot("m6_edit") { AddEditScreen(Samples.edit, AddEditCallbacks()) }

    // ------------------------------------------------------------------ M7 loading, prompts, toasts

    @Test
    fun loading() = shot("m7_loading") { LoadingScreen(Samples.loading, LoadingCallbacks()) }

    @Test
    fun signInPrompt() = shot("m7_sign_in_prompt") {
        SignInPromptScreen(Samples.askBar, Samples.ask, SignInPromptCallbacks())
    }

    @Test
    fun httpAuth() = shot("m7_http_auth") {
        HttpAuthScreen(Samples.authBar, Samples.auth, HttpAuthCallbacks())
    }

    @Test
    fun toasts() = shot("m7_toasts") {
        RouterViewScreen(
            io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewUiState(Samples.toastBar),
            RouterViewCallbacks(),
        ) {
            BlankPage()
            ToastStack(Samples.toasts, Modifier.align(Alignment.BottomCenter))
        }
    }

    // ------------------------------------------------------------------ M1b splash concepts (320x712 frames)

    private fun splash(concept: SplashConcept, time: Float, name: String) =
        shot(name, 320, 712) { SplashFrame(concept, { time }, start = Samples.start) }

    @Test
    @Config(qualifiers = "w320dp-h712dp-xhdpi")
    fun splashDMiddle() = splash(SplashConcept.D, 0.31f, "m1b_splash_d_mid")

    @Test
    @Config(qualifiers = "w320dp-h712dp-xhdpi")
    fun splashDEnd() = splash(SplashConcept.D, 0.93f, "m1b_splash_d_end")

    @Test
    @Config(qualifiers = "w320dp-h712dp-xhdpi")
    fun splashEMiddle() = splash(SplashConcept.E, 0.18f, "m1b_splash_e_mid")

    @Test
    @Config(qualifiers = "w320dp-h712dp-xhdpi")
    fun splashEEnd() = splash(SplashConcept.E, 0.93f, "m1b_splash_e_end")

    @Test
    @Config(qualifiers = "w320dp-h712dp-xhdpi")
    fun splashFMiddle() = splash(SplashConcept.F, 0.38f, "m1b_splash_f_mid")

    @Test
    @Config(qualifiers = "w320dp-h712dp-xhdpi")
    fun splashFEnd() = splash(SplashConcept.F, 0.93f, "m1b_splash_f_end")

    // the owner's mix, at a real phone's size so that it compares with the start page

    private fun splashDF(time: Float, name: String) =
        shot(name) { SplashFrame(SplashConcept.DF, { time }, start = Samples.start) }

    /** The very first frame, before the start page and the router are made: never an empty screen. */
    @Test
    fun splashDFFirstFrame() = shot("m1b_splash_df_first_frame") {
        SplashFrame(SplashConcept.DF, { 0f }, start = Samples.start, warm = false)
    }

    @Test
    fun splashDFOpening() = splashDF(0.36f, "m1b_splash_df_open")

    @Test
    fun splashDFMiddle() = splashDF(0.5f, "m1b_splash_df_mid")

    @Test
    fun splashDFReveal() = splashDF(0.69f, "m1b_splash_df_reveal")

    @Test
    fun splashDFEnd() = splashDF(0.93f, "m1b_splash_df_end")

    /** The first run: the onboarding follows, so no start page comes up under the card. */
    @Test
    fun splashDFFirstRun() = shot("m1b_splash_df_first_run") { SplashFrame(SplashConcept.DF, { 0.93f }) }
}
