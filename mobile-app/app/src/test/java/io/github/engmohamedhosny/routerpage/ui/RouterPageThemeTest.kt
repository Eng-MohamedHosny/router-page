package io.github.engmohamedhosny.routerpage.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.engmohamedhosny.routerpage.ui.theme.MidnightTheme
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.RpPalette
import io.github.engmohamedhosny.routerpage.ui.theme.SkyTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeOption
import io.github.engmohamedhosny.routerpage.ui.theme.VioletTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RouterPageThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun skyIsDefaultLightAndGraphiteDark() {
        var lightPalette: RpPalette? = null
        var lightPrimary: Color? = null
        var lightIsDark: Boolean? = null

        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
                lightPalette = RouterPageTheme.palette
                lightPrimary = MaterialTheme.colorScheme.primary
                lightIsDark = RouterPageTheme.isDark
            }
        }
        composeRule.waitForIdle()

        assertEquals(SkyTheme.light, lightPalette)
        assertEquals(Color(0xFFEDF3F9), lightPalette?.bg)
        assertEquals(Color(0xFF0A7CC2), lightPalette?.accent)
        assertEquals(SkyTheme.light.accent, lightPrimary)
        assertFalse(lightIsDark!!)
    }

    @Test
    fun darkModeUsesGraphiteForSkyDefault() {
        var darkPalette: RpPalette? = null
        var darkBg: Color? = null
        var darkIsDark: Boolean? = null

        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
                darkPalette = RouterPageTheme.palette
                darkBg = MaterialTheme.colorScheme.background
                darkIsDark = RouterPageTheme.isDark
            }
        }
        composeRule.waitForIdle()

        assertEquals(SkyTheme.dark, darkPalette)
        assertEquals(Color(0xFF0F1115), darkPalette?.bg)
        assertEquals(Color(0xFF5CC6FF), darkPalette?.accent)
        assertEquals(SkyTheme.dark.bg, darkBg)
        assertTrue(darkIsDark!!)
    }

    @Test
    fun midnightAndVioletOptionsExposeDistinctDarkPalettes() {
        var midnightDark: RpPalette? = null
        var violetDark: RpPalette? = null

        composeRule.setContent {
            RouterPageTheme(theme = ThemeOption.Midnight.theme, mode = ThemeMode.Dark) {
                midnightDark = RouterPageTheme.palette
            }
            RouterPageTheme(theme = ThemeOption.Violet.theme, mode = ThemeMode.Dark) {
                violetDark = RouterPageTheme.palette
            }
        }
        composeRule.waitForIdle()

        assertEquals(MidnightTheme.dark, midnightDark)
        assertEquals(Color(0xFF081120), midnightDark?.bg)
        assertEquals(VioletTheme.dark, violetDark)
        assertEquals(Color(0xFF0B0A18), violetDark?.bg)
        assertEquals(ThemeOption.Sky, ThemeOption.fromId("unknown"))
        assertEquals(ThemeOption.Midnight, ThemeOption.fromId("midnight"))
        assertEquals(ThemeOption.Violet, ThemeOption.fromId("violet"))
    }

    @Test
    fun lowRamOverridePropagatesViaCompositionLocal() {
        var lowRamFlag: Boolean? = null

        composeRule.setContent {
            RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = true) {
                lowRamFlag = RouterPageTheme.isLowRam
            }
        }
        composeRule.waitForIdle()

        assertTrue(lowRamFlag == true)
    }
}
