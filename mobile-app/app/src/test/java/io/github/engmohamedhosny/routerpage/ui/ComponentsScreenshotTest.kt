package io.github.engmohamedhosny.routerpage.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.components.AddressBadge
import io.github.engmohamedhosny.routerpage.ui.components.AddressPill
import io.github.engmohamedhosny.routerpage.ui.components.BottomSheetMenuContainer
import io.github.engmohamedhosny.routerpage.ui.components.BottomSheetMenuDivider
import io.github.engmohamedhosny.routerpage.ui.components.BottomSheetMenuItem
import io.github.engmohamedhosny.routerpage.ui.components.BottomSheetThemeRow
import io.github.engmohamedhosny.routerpage.ui.components.DangerButton
import io.github.engmohamedhosny.routerpage.ui.components.GlassBackground
import io.github.engmohamedhosny.routerpage.ui.components.GlassSurface
import io.github.engmohamedhosny.routerpage.ui.components.IpChip
import io.github.engmohamedhosny.routerpage.ui.components.LoadingLine
import io.github.engmohamedhosny.routerpage.ui.components.PrimaryButton
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.components.RouterTile
import io.github.engmohamedhosny.routerpage.ui.components.RpIcons
import io.github.engmohamedhosny.routerpage.ui.components.SecondaryButton
import io.github.engmohamedhosny.routerpage.ui.components.StatusDot
import io.github.engmohamedhosny.routerpage.ui.components.TabCountButton
import io.github.engmohamedhosny.routerpage.ui.components.ToastPill
import io.github.engmohamedhosny.routerpage.ui.components.ToastTone
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeOption
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Roborazzi screenshot tests for every M2 design foundation component at 360dp phone width in
 * light (Sky) and dark (Graphite) themes, plus low-RAM solid fallback verification.
 *
 * Reference PNGs live in `mobile-app/app/src/test/snapshots/`.
 * Run `./gradlew testDebugUnitTest -Droborazzi.test.record=true` to regenerate them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class ComponentsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshotDir: File
        get() = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")

    private fun capture(
        name: String,
        mode: ThemeMode,
        lowRam: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = lowRam) {
                Box(modifier = Modifier.width(360.dp)) {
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

    // ------------------------------------------------------------------ GlassBackground
    @Test
    fun glassBackground_light() = capture("glass_background_light", ThemeMode.Light) {
        GlassBackgroundSample()
    }

    @Test
    fun glassBackground_dark() = capture("glass_background_dark", ThemeMode.Dark) {
        GlassBackgroundSample()
    }

    @Composable
    private fun GlassBackgroundSample() {
        GlassBackground(modifier = Modifier.fillMaxWidth().height(200.dp)) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Let's open your router",
                    style = MaterialTheme.typography.headlineLarge,
                    color = RouterPageTheme.palette.fg,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Built for old ISP routers that newer browsers block.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = RouterPageTheme.palette.muted,
                )
            }
        }
    }

    // ------------------------------------------------------------------ GlassSurface
    @Test
    fun glassSurface_light() = capture("glass_surface_light", ThemeMode.Light) {
        GlassSurfaceSample()
    }

    @Test
    fun glassSurface_dark() = capture("glass_surface_dark", ThemeMode.Dark) {
        GlassSurfaceSample()
    }

    @Test
    fun glassSurface_lowRamFallback_light() =
        capture("glass_surface_lowram_light", ThemeMode.Light, lowRam = true) {
            GlassSurfaceSample()
        }

    @Test
    fun glassSurface_lowRamFallback_dark() =
        capture("glass_surface_lowram_dark", ThemeMode.Dark, lowRam = true) {
            GlassSurfaceSample()
        }

    @Composable
    private fun GlassSurfaceSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
        ) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RouterPageTheme.shapes.mainCard,
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        "Let's open your router",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Built for old ISP routers that newer browsers block with security errors.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = RouterPageTheme.palette.muted,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ AddressPill
    @Test
    fun addressPill_light() = capture("address_pill_light", ThemeMode.Light) {
        AddressPillSample()
    }

    @Test
    fun addressPill_dark() = capture("address_pill_dark", ThemeMode.Dark) {
        AddressPillSample()
    }

    @Composable
    private fun AddressPillSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AddressPill(address = "", badge = AddressBadge.Local, onClick = {})
                AddressPill(
                    address = "http://192.168.1.250/html/status.html",
                    badge = AddressBadge.LegacyTls(),
                    onClick = {},
                )
            }
        }
    }

    // ------------------------------------------------------------------ LoadingLine
    @Test
    fun loadingLine_light() = capture("loading_line_light", ThemeMode.Light) {
        LoadingLineSample()
    }

    @Test
    fun loadingLine_dark() = capture("loading_line_dark", ThemeMode.Dark) {
        LoadingLineSample()
    }

    @Composable
    private fun LoadingLineSample() {
        val palette = RouterPageTheme.palette
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth().background(palette.toolbar)) {
                    Text(
                        "Loading (65%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    LoadingLine(progress = 0.65f)
                }
                Column(modifier = Modifier.fillMaxWidth().background(palette.toolbar)) {
                    Text(
                        "Error state",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    LoadingLine(progress = 1f, isError = true)
                }
            }
        }
    }

    // ------------------------------------------------------------------ IpChip
    @Test
    fun ipChip_light() = capture("ip_chip_light", ThemeMode.Light) {
        IpChipSample()
    }

    @Test
    fun ipChip_dark() = capture("ip_chip_dark", ThemeMode.Dark) {
        IpChipSample()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun IpChipSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                IpChip(ip = "192.168.1.250", isRecent = true, onClick = {})
                IpChip(ip = "192.168.1.1", isRecent = true, onClick = {})
                IpChip(ip = "192.168.0.1", isRecent = false, onClick = {})
                IpChip(ip = "192.168.1.254", isRecent = false, onClick = {})
                IpChip(ip = "10.0.0.1", isRecent = false, onClick = {})
            }
        }
    }

    // ------------------------------------------------------------------ StatusDot
    @Test
    fun statusDot_light() = capture("status_dot_light", ThemeMode.Light) {
        StatusDotSample()
    }

    @Test
    fun statusDot_dark() = capture("status_dot_dark", ThemeMode.Dark) {
        StatusDotSample()
    }

    @Composable
    private fun StatusDotSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                StatusDot(RouterStatus.Online)
                StatusDot(RouterStatus.Offline)
                StatusDot(RouterStatus.Checking)
            }
        }
    }

    // ------------------------------------------------------------------ RouterTile
    @Test
    fun routerTile_light() = capture("router_tile_light", ThemeMode.Light) {
        RouterTileSample()
    }

    @Test
    fun routerTile_dark() = capture("router_tile_dark", ThemeMode.Dark) {
        RouterTileSample()
    }

    @Composable
    private fun RouterTileSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RouterTile(
                    name = "Home router",
                    ip = "192.168.1.250",
                    status = RouterStatus.Online,
                    savedSignInUser = "admin",
                    onClick = {},
                    onMoreClick = {},
                    modifier = Modifier.weight(1f),
                )
                RouterTile(
                    name = "Upstairs extender",
                    ip = "192.168.1.3",
                    status = RouterStatus.Offline,
                    savedSignInUser = null,
                    onClick = {},
                    onMoreClick = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    // ------------------------------------------------------------------ Buttons
    @Test
    fun buttons_light() = capture("buttons_light", ThemeMode.Light) {
        ButtonsSample()
    }

    @Test
    fun buttons_dark() = capture("buttons_dark", ThemeMode.Dark) {
        ButtonsSample()
    }

    @Composable
    private fun ButtonsSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = "Open",
                        trailingIcon = RpIcons.ArrowForward,
                        onClick = {},
                    )
                    SecondaryButton(
                        text = "Edit router",
                        onClick = {},
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = "Add router",
                        leadingIcon = RpIcons.Plus,
                        onClick = {},
                    )
                    DangerButton(
                        text = "Remove",
                        onClick = {},
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ ToastPill
    @Test
    fun toastPill_light() = capture("toast_pill_light", ThemeMode.Light) {
        ToastPillSample()
    }

    @Test
    fun toastPill_dark() = capture("toast_pill_dark", ThemeMode.Dark) {
        ToastPillSample()
    }

    @Composable
    private fun ToastPillSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ToastPill(message = "Home router answered in 3 ms", tone = ToastTone.Ok)
                ToastPill(message = "Wrong username or password", tone = ToastTone.Bad)
            }
        }
    }

    // ------------------------------------------------------------------ BottomSheetMenu
    @Test
    fun bottomSheetMenu_light() = capture("bottom_sheet_menu_light", ThemeMode.Light) {
        BottomSheetMenuSample()
    }

    @Test
    fun bottomSheetMenu_dark() = capture("bottom_sheet_menu_dark", ThemeMode.Dark) {
        BottomSheetMenuSample()
    }

    @Composable
    private fun BottomSheetMenuSample() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(top = 14.dp, start = 10.dp, end = 10.dp),
        ) {
            BottomSheetMenuContainer(header = "Home router · 192.168.1.250") {
                BottomSheetMenuItem(icon = RpIcons.Router, label = "My routers", onClick = {})
                BottomSheetMenuItem(icon = RpIcons.Pulse, label = "Check connection", onClick = {})
                BottomSheetMenuItem(icon = RpIcons.Edit, label = "Edit…", onClick = {})
                BottomSheetMenuDivider()
                BottomSheetThemeRow(selected = ThemeOption.Sky, onSelect = {})
                BottomSheetMenuDivider()
                BottomSheetMenuItem(
                    icon = RpIcons.Trash,
                    label = "Remove",
                    destructive = true,
                    onClick = {},
                )
            }
        }
    }

    // ------------------------------------------------------------------ TabCountButton + Top Bar
    @Test
    fun tabCountButton_light() = capture("tab_count_button_light", ThemeMode.Light) {
        TabCountSample()
    }

    @Test
    fun tabCountButton_dark() = capture("tab_count_button_dark", ThemeMode.Dark) {
        TabCountSample()
    }

    @Composable
    private fun TabCountSample() {
        val palette = RouterPageTheme.palette
        GlassBackground(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Realistic 360dp router-view top bar composition
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.toolbar),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(RpIcons.Back),
                                contentDescription = "Back",
                                tint = palette.fg,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        AddressPill(
                            address = "192.168.1.250",
                            badge = AddressBadge.LegacyTls(),
                            onClick = {},
                            modifier = Modifier.weight(1f),
                        )
                        TabCountButton(count = 2, onClick = {})
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(RpIcons.DotsVertical),
                                contentDescription = "Menu",
                                tint = palette.fg,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    LoadingLine(progress = 0.65f)
                }

                // Standalone TabCountButton variants
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TabCountButton(count = 1, onClick = {})
                    TabCountButton(count = 4, active = true, onClick = {})
                    TabCountButton(count = 12, onClick = {})
                }
            }
        }
    }

    // ------------------------------------------------------------------ Unified Component Gallery
    @Test
    fun componentGallery_light() = capture("component_gallery_light", ThemeMode.Light) {
        ComponentGallery()
    }

    @Test
    fun componentGallery_dark() = capture("component_gallery_dark", ThemeMode.Dark) {
        ComponentGallery()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun ComponentGallery() {
        val palette = RouterPageTheme.palette
        GlassBackground(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Top bar with AddressPill + TabCountButton + LoadingLine
                Column(modifier = Modifier.fillMaxWidth().background(palette.toolbar)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(RpIcons.Back),
                                contentDescription = null,
                                tint = palette.fg,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        AddressPill(
                            address = "192.168.1.250",
                            badge = AddressBadge.LegacyTls(),
                            onClick = {},
                            modifier = Modifier.weight(1f),
                        )
                        TabCountButton(count = 2, onClick = {})
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(RpIcons.DotsVertical),
                                contentDescription = null,
                                tint = palette.fg,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    LoadingLine(progress = 0.65f)
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RouterPageTheme.shapes.mainCard,
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                "Let's open your router",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Built for old ISP routers that newer browsers block.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                            )
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IpChip(ip = "192.168.1.250", isRecent = true, onClick = {})
                                IpChip(ip = "192.168.1.1", isRecent = false, onClick = {})
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryButton(
                                    text = "Open",
                                    trailingIcon = RpIcons.ArrowForward,
                                    onClick = {},
                                )
                                SecondaryButton(text = "Edit router", onClick = {})
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RouterTile(
                            name = "Home router",
                            ip = "192.168.1.250",
                            status = RouterStatus.Online,
                            savedSignInUser = "admin",
                            onClick = {},
                            onMoreClick = {},
                            modifier = Modifier.weight(1f),
                        )
                        RouterTile(
                            name = "Upstairs AP",
                            ip = "192.168.1.3",
                            status = RouterStatus.Offline,
                            savedSignInUser = null,
                            onClick = {},
                            onMoreClick = {},
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        ToastPill(message = "Home router answered in 3 ms", tone = ToastTone.Ok)
                    }

                    BottomSheetMenuContainer(header = "Home router · 192.168.1.250") {
                        BottomSheetMenuItem(icon = RpIcons.Router, label = "My routers", onClick = {})
                        BottomSheetMenuItem(
                            icon = RpIcons.Trash,
                            label = "Remove",
                            destructive = true,
                            onClick = {},
                        )
                    }
                }
            }
        }
    }
}
