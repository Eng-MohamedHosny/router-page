package io.github.engmohamedhosny.routerpage

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The app is English and left-to-right on every phone, whatever the phone's language, until it has a
 * full Arabic translation. Without this an Arabic phone mirrors the layout, mixes in stray translated
 * strings and writes numbers in Arabic-Indic digits.
 */
object AppLocale {
    val locale: Locale = Locale.US

    /** For `attachBaseContext`: [base] with the app's locale and a left-to-right layout. */
    fun wrap(base: Context): Context {
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
