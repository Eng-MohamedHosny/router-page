package io.github.engmohamedhosny.routerpage.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.ui.components.AddressBadge
import io.github.engmohamedhosny.routerpage.ui.components.AddressPill
import io.github.engmohamedhosny.routerpage.ui.components.GlassBackground
import io.github.engmohamedhosny.routerpage.ui.components.IpChip
import io.github.engmohamedhosny.routerpage.ui.components.LoadingLine
import io.github.engmohamedhosny.routerpage.ui.components.PrimaryButton
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.components.RouterTile
import io.github.engmohamedhosny.routerpage.ui.components.RpIcons
import io.github.engmohamedhosny.routerpage.ui.components.SecondaryButton
import io.github.engmohamedhosny.routerpage.ui.components.TabCountButton
import io.github.engmohamedhosny.routerpage.ui.components.ToastPill
import io.github.engmohamedhosny.routerpage.ui.components.ToastTone
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Arabic (ar-EG) RTL Roborazzi screenshot verification at 360dp phone width, loading
 * `res/values-ar/strings.xml` and Android native RTL layout direction.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-rEG-ldrtl-w360dp-h800dp-xhdpi")
class RtlComponentsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshotDir: File
        get() = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots")

    private fun capture(name: String, mode: ThemeMode) {
        composeRule.setContent {
            RouterPageTheme(mode = mode, isLowRamOverride = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    RtlArabicShowcase()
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
    fun rtlArabic_light() = capture("rtl_arabic_showcase_light", ThemeMode.Light)

    @Test
    fun rtlArabic_dark() = capture("rtl_arabic_showcase_dark", ThemeMode.Dark)

    @Composable
    private fun RtlArabicShowcase() {
        GlassBackground(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AddressPill(address = "", badge = AddressBadge.Local, onClick = {})
                AddressPill(
                    address = "http://192.168.1.250/",
                    badge = AddressBadge.LegacyTls(),
                    onClick = {},
                )
                LoadingLine(progress = 0.65f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IpChip(ip = "192.168.1.250", isRecent = true, onClick = {})
                    IpChip(ip = "192.168.1.1", isRecent = false, onClick = {})
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RouterTile(
                        name = "راوتر المنزل",
                        ip = "192.168.1.250",
                        status = RouterStatus.Online,
                        savedSignInUser = "admin",
                        onClick = {},
                        onMoreClick = {},
                        modifier = Modifier.weight(1f),
                    )
                    RouterTile(
                        name = "مقوّي الإشارة",
                        ip = "192.168.1.3",
                        status = RouterStatus.Offline,
                        savedSignInUser = null,
                        onClick = {},
                        onMoreClick = {},
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryButton(text = "فتح", trailingIcon = RpIcons.ArrowForward, onClick = {})
                    SecondaryButton(text = "تعديل", onClick = {})
                    TabCountButton(count = 3, active = true, onClick = {})
                }
                ToastPill(message = "تم تسجيل الدخول تلقائيًا", tone = ToastTone.Ok)
            }
        }
    }
}
