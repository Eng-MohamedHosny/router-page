package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardRouterTopBar
import io.github.engmohamedhosny.routerpage.ui.screens.common.MockRouterPageBackdrop
import io.github.engmohamedhosny.routerpage.ui.screens.common.TopBarBadge
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.BrowserMenuSheet
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.BrowserMenuSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsRow
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsSheet
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsValueTone
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.FindOnPageBar
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.FindOnPageBarState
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
class SheetsScreenshotTest {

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

    @Composable
    private fun SheetBackdropFrame(
        menuHighlighted: Boolean,
        sheet: @Composable () -> Unit,
    ) {
        Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            Column(modifier = Modifier.fillMaxSize()) {
                BoardRouterTopBar(
                    address = "192.168.1.250",
                    badge = TopBarBadge.LegacyTls(),
                    tabCount = 2,
                    menuHighlighted = menuHighlighted,
                    onBackClick = {},
                    onMenuClick = {},
                )
                MockRouterPageBackdrop(modifier = Modifier.weight(1f))
            }
            Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.scrim))
            Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                sheet()
            }
        }
    }

    @Test
    fun sheets_menu_light() = capture("sheets_menu_light", ThemeMode.Light) {
        SheetBackdropFrame(menuHighlighted = true) {
            BrowserMenuSheet(
                state = BrowserMenuSheetState(),
                onAction = {},
                onZoomOut = {},
                onZoomIn = {},
                onSelectTheme = {},
            )
        }
    }

    @Test
    fun sheets_menu_dark() = capture("sheets_menu_dark", ThemeMode.Dark) {
        SheetBackdropFrame(menuHighlighted = true) {
            BrowserMenuSheet(
                state = BrowserMenuSheetState(),
                onAction = {},
                onZoomOut = {},
                onZoomIn = {},
                onSelectTheme = {},
            )
        }
    }

    @Test
    fun sheets_diagnostics_light() = capture("sheets_diagnostics_light", ThemeMode.Light) {
        SheetBackdropFrame(menuHighlighted = false) {
            DiagnosticsSheet(
                state = DiagnosticsSheetState(),
                onCopyDiagnostics = {},
            )
        }
    }

    @Test
    fun sheets_diagnostics_dark() = capture("sheets_diagnostics_dark", ThemeMode.Dark) {
        SheetBackdropFrame(menuHighlighted = false) {
            DiagnosticsSheet(
                state = DiagnosticsSheetState(),
                onCopyDiagnostics = {},
            )
        }
    }

    /** A certificate name longer than the sheet: it wraps, and the label stays on one line. */
    @Test
    fun sheets_diagnostics_long_values() = capture("sheets_diagnostics_long", ThemeMode.Light) {
        SheetBackdropFrame(menuHighlighted = false) {
            DiagnosticsSheet(
                state = DiagnosticsSheetState(
                    rows = listOf(
                        DiagnosticsRow("TLS version", "TLS 1.0", DiagnosticsValueTone.Warn),
                        DiagnosticsRow("Cipher", "ECDHE_RSA_WITH_AES_256_CBC_SHA384"),
                        DiagnosticsRow(
                            "Issued to",
                            "CN=HG531 V1.home.gateway,OU=Home Gateway Product Line,O=Huawei Technologies,C=CN",
                        ),
                        DiagnosticsRow("Secure renegotiation", "No", DiagnosticsValueTone.Warn),
                        DiagnosticsRow("Network", "Wi-Fi network with a rather long name · VPN on"),
                    ),
                ),
                onCopyDiagnostics = {},
            )
        }
    }

    @Test
    fun sheets_find_bar_light() = capture("sheets_find_bar_light", ThemeMode.Light) {
        Column(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            FindOnPageBar(
                state = FindOnPageBarState(),
                onQueryChange = {},
                onPreviousMatch = {},
                onNextMatch = {},
                onClose = {},
            )
            MockRouterPageBackdrop(modifier = Modifier.weight(1f))
        }
    }

    @Test
    fun sheets_find_bar_dark() = capture("sheets_find_bar_dark", ThemeMode.Dark) {
        Column(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.bg)) {
            FindOnPageBar(
                state = FindOnPageBarState(),
                onQueryChange = {},
                onPreviousMatch = {},
                onNextMatch = {},
                onClose = {},
            )
            MockRouterPageBackdrop(modifier = Modifier.weight(1f))
        }
    }
}
