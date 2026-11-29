package io.github.engmohamedhosny.routerpage

import android.util.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** On a phone set to Arabic the app stays English and left-to-right, with Latin digits. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ar-rEG-ldrtl")
class AppLocaleTest {
    @Test
    fun anArabicPhoneGetsEnglishLeftToRight() {
        val phone = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(LayoutDirection.RTL, phone.resources.configuration.layoutDirection)

        val app = AppLocale.wrap(phone)
        assertEquals(LayoutDirection.LTR, app.resources.configuration.layoutDirection)
        assertEquals("en", app.resources.configuration.locales[0].language)
        assertEquals("Graphite", app.getString(R.string.rp_theme_graphite))
        assertEquals("See all 1", String.format("See all %d", 1))
    }
}
