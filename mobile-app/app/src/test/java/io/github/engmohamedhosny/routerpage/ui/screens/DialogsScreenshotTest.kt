package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardGlassCanvas
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardRouterTopBar
import io.github.engmohamedhosny.routerpage.ui.screens.common.MockRouterPageBackdrop
import io.github.engmohamedhosny.routerpage.ui.screens.common.TopBarBadge
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.EmptyStateScreen
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.EmptyStateUiState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.EmptyStateVariant
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.ExternalLinkDialog
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.ExternalLinkDialogState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.FileSavedToast
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.HttpAuthDialog
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.HttpAuthDialogState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.MockWpsPopupContent
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.RouterPopupSheet
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.RouterPopupSheetState
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.SaveFileDialog
import io.github.engmohamedhosny.routerpage.ui.screens.dialogs.SaveFileDialogState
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
class DialogsScreenshotTest {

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
    private fun DialogBackdropFrame(
        address: String = "192.168.1.250",
        badge: TopBarBadge = TopBarBadge.None,
        tabCount: Int? = null,
        loadingProgress: Float? = null,
        overlay: @Composable () -> Unit,
    ) {
        BoardGlassCanvas(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                BoardRouterTopBar(
                    address = address,
                    badge = badge,
                    tabCount = tabCount,
                    loadingProgress = loadingProgress,
                    onBackClick = {},
                    onMenuClick = {},
                )
                Box(modifier = Modifier.weight(1f)) {
                    MockRouterPageBackdrop(showWlanRows = false)
                    Box(modifier = Modifier.fillMaxSize().background(RouterPageTheme.palette.scrim))
                }
            }
            overlay()
        }
    }

    @Test
    fun dialogs_external_link_light() = capture("dialogs_external_link_light", ThemeMode.Light) {
        DialogBackdropFrame {
            ExternalLinkDialog(
                state = ExternalLinkDialogState(),
                onCancel = {},
                onOpenInBrowser = {},
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 230.dp),
            )
        }
    }

    @Test
    fun dialogs_external_link_dark() = capture("dialogs_external_link_dark", ThemeMode.Dark) {
        DialogBackdropFrame {
            ExternalLinkDialog(
                state = ExternalLinkDialogState(),
                onCancel = {},
                onOpenInBrowser = {},
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 230.dp),
            )
        }
    }

    @Test
    fun dialogs_save_file_light() = capture("dialogs_save_file_light", ThemeMode.Light) {
        DialogBackdropFrame {
            Box(modifier = Modifier.fillMaxSize()) {
                SaveFileDialog(
                    state = SaveFileDialogState(),
                    onCancel = {},
                    onSave = {},
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 230.dp),
                )
                FileSavedToast(
                    onOpenFile = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                )
            }
        }
    }

    @Test
    fun dialogs_save_file_dark() = capture("dialogs_save_file_dark", ThemeMode.Dark) {
        DialogBackdropFrame {
            Box(modifier = Modifier.fillMaxSize()) {
                SaveFileDialog(
                    state = SaveFileDialogState(),
                    onCancel = {},
                    onSave = {},
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 230.dp),
                )
                FileSavedToast(
                    onOpenFile = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                )
            }
        }
    }

    @Test
    fun dialogs_popup_light() = capture("dialogs_popup_light", ThemeMode.Light) {
        DialogBackdropFrame {
            RouterPopupSheet(
                state = RouterPopupSheetState(),
                onClose = {},
                modifier = Modifier.padding(top = 40.dp),
            ) {
                MockWpsPopupContent()
            }
        }
    }

    @Test
    fun dialogs_popup_dark() = capture("dialogs_popup_dark", ThemeMode.Dark) {
        DialogBackdropFrame {
            RouterPopupSheet(
                state = RouterPopupSheetState(),
                onClose = {},
                modifier = Modifier.padding(top = 40.dp),
            ) {
                MockWpsPopupContent()
            }
        }
    }

    @Test
    fun dialogs_http_auth_light() = capture("dialogs_http_auth_light", ThemeMode.Light) {
        DialogBackdropFrame(
            address = "192.168.1.3",
            badge = TopBarBadge.Local(),
            tabCount = 2,
            loadingProgress = 0.40f,
        ) {
            HttpAuthDialog(
                state = HttpAuthDialogState(),
                onUsernameChange = {},
                onPasswordChange = {},
                onRememberChange = {},
                onCancel = {},
                onSignIn = {},
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 190.dp),
            )
        }
    }

    @Test
    fun dialogs_http_auth_dark() = capture("dialogs_http_auth_dark", ThemeMode.Dark) {
        DialogBackdropFrame(
            address = "192.168.1.3",
            badge = TopBarBadge.Local(),
            tabCount = 2,
            loadingProgress = 0.40f,
        ) {
            HttpAuthDialog(
                state = HttpAuthDialogState(),
                onUsernameChange = {},
                onPasswordChange = {},
                onRememberChange = {},
                onCancel = {},
                onSignIn = {},
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 190.dp),
            )
        }
    }

    @Test
    fun dialogs_empty_routers_light() = capture("dialogs_empty_routers_light", ThemeMode.Light) {
        EmptyStateScreen(
            state = EmptyStateUiState(variant = EmptyStateVariant.NoRoutersSaved),
            onPrimaryClick = {},
            onSecondaryClick = {},
        )
    }

    @Test
    fun dialogs_empty_routers_dark() = capture("dialogs_empty_routers_dark", ThemeMode.Dark) {
        EmptyStateScreen(
            state = EmptyStateUiState(variant = EmptyStateVariant.NoRoutersSaved),
            onPrimaryClick = {},
            onSecondaryClick = {},
        )
    }

    @Test
    fun dialogs_empty_scan_light() = capture("dialogs_empty_scan_light", ThemeMode.Light) {
        EmptyStateScreen(
            state = EmptyStateUiState(variant = EmptyStateVariant.ScanFoundNothing),
            onPrimaryClick = {},
            onSecondaryClick = {},
        )
    }

    @Test
    fun dialogs_empty_scan_dark() = capture("dialogs_empty_scan_dark", ThemeMode.Dark) {
        EmptyStateScreen(
            state = EmptyStateUiState(variant = EmptyStateVariant.ScanFoundNothing),
            onPrimaryClick = {},
            onSecondaryClick = {},
        )
    }
}
