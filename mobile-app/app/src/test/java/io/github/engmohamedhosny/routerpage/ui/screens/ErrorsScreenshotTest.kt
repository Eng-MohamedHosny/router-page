package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.screens.errors.ErrorPageVariant
import io.github.engmohamedhosny.routerpage.ui.screens.errors.RouterErrorPageState
import io.github.engmohamedhosny.routerpage.ui.screens.errors.RouterErrorScreen
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
class ErrorsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshotDir: File
        get() = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")

    private fun capture(name: String, mode: ThemeMode, state: RouterErrorPageState) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                    RouterErrorScreen(
                        state = state,
                        tabCount = 2,
                        topBar = TopBarCallbacks(),
                        onPrimaryAction = {},
                        onSecondaryAction = {},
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

    private fun cantReachState() = RouterErrorPageState.fromProxyError(
        errorCode = "timeout",
        address = "192.168.1.3",
        routerName = "Upstairs extender",
        wifiSsid = "Home-5G",
        wifiSubnet = "192.168.1.x",
        waitedSeconds = 5,
        scheme = "http",
    )

    private fun wifiOffState() = RouterErrorPageState.fromProxyError(
        errorCode = "no-lan-network",
        address = "192.168.1.3",
    )

    private fun vpnState() = RouterErrorPageState.fromProxyError(
        errorCode = "vpn-lockdown",
        address = "192.168.1.3",
    )

    private fun permissionDeniedState() = RouterErrorPageState.fromProxyError(
        errorCode = RouterErrorPageState.CODE_LOCAL_NETWORK_DENIED,
        address = "192.168.1.3",
    )

    private fun webViewTooOldState() = RouterErrorPageState.fromProxyError(
        errorCode = RouterErrorPageState.CODE_WEBVIEW_TOO_OLD,
        address = "192.168.1.3",
        currentWebViewVersion = 95,
        minWebViewVersion = 108,
    )

    // ------------------------------------------------------------------ Board M8 screens (Light + Dark)
    @Test fun errors_cant_reach_light() = capture("errors_cant_reach_light", ThemeMode.Light, cantReachState())
    @Test fun errors_cant_reach_dark() = capture("errors_cant_reach_dark", ThemeMode.Dark, cantReachState())

    @Test fun errors_wifi_off_light() = capture("errors_wifi_off_light", ThemeMode.Light, wifiOffState())
    @Test fun errors_wifi_off_dark() = capture("errors_wifi_off_dark", ThemeMode.Dark, wifiOffState())

    @Test fun errors_vpn_light() = capture("errors_vpn_light", ThemeMode.Light, vpnState())
    @Test fun errors_vpn_dark() = capture("errors_vpn_dark", ThemeMode.Dark, vpnState())

    @Test fun errors_permission_light() = capture("errors_permission_light", ThemeMode.Light, permissionDeniedState())
    @Test fun errors_permission_dark() = capture("errors_permission_dark", ThemeMode.Dark, permissionDeniedState())

    @Test fun errors_webview_light() = capture("errors_webview_light", ThemeMode.Light, webViewTooOldState())
    @Test fun errors_webview_dark() = capture("errors_webview_dark", ThemeMode.Dark, webViewTooOldState())

    // ------------------------------------------------------------------ Additional proxy error codes
    @Test fun errors_out_of_scope_light() = capture(
        "errors_out_of_scope_light",
        ThemeMode.Light,
        RouterErrorPageState.fromProxyError("out-of-scope", "https://example.com"),
    )

    @Test fun errors_out_of_scope_dark() = capture(
        "errors_out_of_scope_dark",
        ThemeMode.Dark,
        RouterErrorPageState.fromProxyError("out-of-scope", "https://example.com"),
    )

    @Test fun errors_tls_handshake_light() = capture(
        "errors_tls_handshake_light",
        ThemeMode.Light,
        RouterErrorPageState.fromProxyError("tls-handshake", "192.168.1.250", "Home router"),
    )

    @Test fun errors_tls_handshake_dark() = capture(
        "errors_tls_handshake_dark",
        ThemeMode.Dark,
        RouterErrorPageState.fromProxyError("tls-handshake", "192.168.1.250", "Home router"),
    )

    @Test fun errors_pin_mismatch_light() = capture(
        "errors_pin_mismatch_light",
        ThemeMode.Light,
        RouterErrorPageState.fromProxyError("pin-mismatch", "192.168.1.250", "Home router"),
    )

    @Test fun errors_pin_mismatch_dark() = capture(
        "errors_pin_mismatch_dark",
        ThemeMode.Dark,
        RouterErrorPageState.fromProxyError("pin-mismatch", "192.168.1.250", "Home router"),
    )

    @Test fun errors_bad_response_light() = capture(
        "errors_bad_response_light",
        ThemeMode.Light,
        RouterErrorPageState.fromProxyError("bad-response", "192.168.1.250", "Home router", scheme = "http"),
    )

    @Test fun errors_bad_response_dark() = capture(
        "errors_bad_response_dark",
        ThemeMode.Dark,
        RouterErrorPageState.fromProxyError("bad-response", "192.168.1.250", "Home router", scheme = "http"),
    )

    // ------------------------------------------------------------------ Actions and top bar
    @Test
    fun offersHttpsOnlyForRouterPagesThatFailedOverHttp() {
        fun offers(code: String, scheme: String?) =
            RouterErrorPageState.fromProxyError(code, "192.168.1.1", scheme = scheme).offersHttps

        listOf("dns", "unreachable", "timeout", "bad-response").forEach { code ->
            assertTrue(code, offers(code, "http"))
            assertFalse(code, offers(code, "https"))
            assertFalse(code, offers(code, null))
        }
        listOf("tls-handshake", "pin-mismatch").forEach { assertFalse(it, offers(it, "https")) }
        listOf(
            "no-lan-network",
            "vpn-lockdown",
            "out-of-scope",
            RouterErrorPageState.CODE_LOCAL_NETWORK_DENIED,
            RouterErrorPageState.CODE_WEBVIEW_TOO_OLD,
        ).forEach { assertFalse(it, offers(it, "http")) }
    }

    @Test
    fun errorScreenActionsAndTopBarReportTheirTaps() {
        val taps = mutableListOf<String>()
        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                    RouterErrorScreen(
                        state = cantReachState(),
                        tabCount = 2,
                        topBar = TopBarCallbacks(
                            onAddressClick = { taps += "address" },
                            onTabs = { taps += "tabs" },
                        ),
                        onPrimaryAction = { taps += it.name },
                        onSecondaryAction = { taps += it.name },
                    )
                }
            }
        }
        composeRule.onNodeWithText("192.168.1.3").performClick()
        composeRule.onNodeWithContentDescription("2 open tabs").performClick()
        composeRule.onNodeWithText("Open https").performScrollTo().performClick()
        composeRule.onNodeWithText("Copy report").performScrollTo().performClick()
        assertEquals(listOf("address", "tabs", "OpenHttps", "CopyReport"), taps)
    }

    // ------------------------------------------------------------------ Proxy error code mapping
    @Test
    fun mapsAllProxyErrorCodesToExpectedVariants() {
        val cases = mapOf(
            "out-of-scope" to ErrorPageVariant.OutOfScope,
            "dns" to ErrorPageVariant.CantReach,
            "unreachable" to ErrorPageVariant.CantReach,
            "timeout" to ErrorPageVariant.CantReach,
            "tls-handshake" to ErrorPageVariant.TlsHandshake,
            "pin-mismatch" to ErrorPageVariant.CertificateChanged,
            "vpn-lockdown" to ErrorPageVariant.VpnBlocking,
            "no-lan-network" to ErrorPageVariant.WifiOff,
            "bad-response" to ErrorPageVariant.BadResponse,
            RouterErrorPageState.CODE_LOCAL_NETWORK_DENIED to ErrorPageVariant.LocalNetworkPermissionDenied,
            RouterErrorPageState.CODE_WEBVIEW_TOO_OLD to ErrorPageVariant.WebViewTooOld,
        )
        cases.forEach { (code, expected) ->
            val state = RouterErrorPageState.fromProxyError(code, "192.168.1.1")
            assertEquals("Code $code should map to $expected", expected, state.variant)
        }
        val unknown = RouterErrorPageState.fromProxyError("custom-proxy-err", "192.168.1.1")
        assertEquals(ErrorPageVariant.CantReach, unknown.variant)
        assertNotNull(unknown.fallbackExplanation)
    }
}
