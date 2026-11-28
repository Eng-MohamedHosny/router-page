package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.signin.ConfirmReason
import io.github.engmohamedhosny.routerpage.signin.ConfirmRequest
import io.github.engmohamedhosny.routerpage.signin.SavedRouter
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.RouterPopupSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptUiState
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingScreen
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingStep
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingUiState
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabCardUi
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabKind
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsScreen
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsUiState
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.screens.errors.RouterErrorPageState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.ui.screens.loading.ToastStack
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartScreen
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartUiState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.LegacyStripState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewUiState
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.web.SignInText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The screens as the app composes them, from fake data through the same mapping functions. PNGs:
 * `app/src/test/snapshots/wired/`. Record with
 * `./gradlew testDebugUnitTest --tests '*WiredScreens*' -Droborazzi.test.record=true`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class WiredScreensScreenshotTest(private val mode: ThemeMode) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun modes(): List<Array<Any>> = listOf(arrayOf(ThemeMode.Light), arrayOf(ThemeMode.Dark))
    }

    @get:Rule
    val composeRule = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(Modifier.requiredSize(360.dp, 800.dp).background(RouterPageTheme.palette.bg)) { content() }
            }
        }
        composeRule.waitForIdle()
        val dir = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots", "wired")
        dir.mkdirs()
        composeRule.onRoot().captureRoboImage(
            filePath = File(dir, "${name}_${mode.name.lowercase()}.png").absolutePath,
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
            ),
        )
    }

    private val routers = listOf(
        SavedRouter("r1", "Home router", "192.168.1.250", user = "admin", passwordRef = "r1"),
        SavedRouter("r2", "Upstairs AP", "192.168.1.3"),
    )

    private val bar = TopBarState(
        pill = AddressPillContent.Page(securityFor("https://192.168.1.250", "1.0"), "192.168.1.250"),
        tabCount = 2,
    )

    private fun page(change: (RouterPageUi) -> RouterPageUi = { it }): @Composable () -> Unit = {
        val ui = change(
            RouterPageUi(
                view = RouterViewUiState(topBar = bar, legacyStrip = LegacyStripState("1.0", "admin")),
                routerName = "Home router",
                image = RouterImage.White2c.res,
            ),
        )
        RouterPageView(ui, RouterPageActions(), page = { FakeRouterPage() })
    }

    @Composable
    private fun FakeRouterPage() {
        Column(Modifier.fillMaxSize().background(Color.White).padding(16.dp)) {
            Text("HG531 V1", color = Color(0xFF1B4A86), fontSize = 20.sp)
            Text("(the router's own page, drawn by the WebView)", color = Color.Gray, fontSize = 12.sp)
        }
    }

    @Test
    fun start() = shot("start") {
        StartScreen(
            StartUiState(
                tabCount = 1,
                chips = Addresses.chips(listOf("192.168.1.250"), listOf("192.168.1.1")),
                routers = startRouters(routers, mapOf("r1" to RouterStatus.Online)) { RouterImage.White2c },
            ),
            StartCallbacks(),
        )
    }

    @Test
    fun routerPageSignedIn() = shot("router_signed_in") {
        page()()
        ToastStack(listOf(RouterToast.SignedIn("admin")), Modifier.fillMaxSize().padding(top = 700.dp))
    }

    @Test
    fun routerPageLoading() = shot("router_loading") {
        page { ui ->
            ui.copy(
                loading = LoadingUiState(
                    topBar = bar.copy(loadingProgress = 0.6f),
                    routerName = "Home router",
                    address = "192.168.1.250",
                    steps = loadingSteps(
                        LoadingFacts(
                            address = "192.168.1.250",
                            https = true,
                            tlsVersion = "1.0",
                            signInUser = "admin",
                            pageStarted = true,
                            signInPhase = SignInPhase.InProgress,
                        ),
                    ),
                ),
            )
        }()
    }

    @Test
    fun routerPageError() = shot("router_error") {
        page { ui ->
            ui.copy(error = RouterErrorPageState.fromProxyError("timeout", "192.168.1.9", "192.168.1.9", scheme = "http"))
        }()
    }

    @Test
    fun certificateChangedQuestion() = shot("router_confirm_certificate") {
        page { ui ->
            ui.copy(
                confirmWarns = true,
                confirm = SignInText.confirm(
                    ConfirmRequest("r1", "Home router", "192.168.1.250", "admin", ConfirmReason.CERT_CHANGED),
                ),
            )
        }()
    }

    @Test
    fun tabClosedUndo() = shot("tabs_undo") {
        TabsScreen(
            TabsUiState(
                tabs = listOf(
                    TabCardUi("1", "Home router", "192.168.1.250", TabKind.Router("Home router"), selected = true),
                    TabCardUi("3", "", "", TabKind.Start),
                ),
                limit = 4,
                closed = "Upstairs AP",
            ),
            TabsCallbacks(),
        )
    }

    @Test
    fun addressBarEditing() = shot("address_editing") {
        StartScreen(StartUiState(tabCount = 2), StartCallbacks())
        AddressEditing("192.168.1.250", 2, TopBarCallbacks(), onDismiss = {})
    }

    @Test
    fun onboardingSignIn() = shot("onboarding_sign_in") {
        SystemBars {
            OnboardingScreen(
                state = OnboardingUiState(
                    step = OnboardingStep.SaveRouter,
                    rememberSignIn = true,
                    user = "admin",
                    password = "not-shown",
                ),
                onSkip = {},
                onBack = {},
                onNext = {},
            )
        }
    }

    @Test
    fun routerPagePrompt() = shot("router_sign_in_prompt") {
        page { ui ->
            ui.copy(prompt = SignInPromptUiState("Home router", "192.168.1.250", "admin", RouterImage.White2c.res))
        }()
    }

    @Test
    fun routerPagePopup() = shot("router_popup") {
        page { ui -> ui.copy(popup = RouterPopupSheetState("Home router", "192.168.1.250/wlan_wps.html")) }()
    }

    @Test
    fun removeQuestion() = shot("remove_question") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Dialog(onDismiss = {}) {
                QuestionCard(
                    title = "Remove Home router?",
                    body = "The router and its saved sign-in are deleted from this phone.",
                    confirmLabel = "Remove",
                    cancelLabel = "Cancel",
                    onConfirm = {},
                    onCancel = {},
                )
            }
        }
    }
}
