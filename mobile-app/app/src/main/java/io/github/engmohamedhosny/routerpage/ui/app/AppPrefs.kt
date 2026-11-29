package io.github.engmohamedhosny.routerpage.ui.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.engmohamedhosny.routerpage.ui.components.HeroRouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.routerImageOf
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.splash.DefaultSplashConcept
import io.github.engmohamedhosny.routerpage.ui.screens.splash.SplashConcept
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeOption
import io.github.engmohamedhosny.routerpage.update.UpdateStore

/**
 * The app's own settings, observable by Compose. No secrets: passwords are only ever in the vault.
 * Excluded from backups with everything else (`data_extraction_rules.xml`).
 */
class AppPrefs(private val store: SharedPreferences) : UpdateStore {

    constructor(context: Context) : this(context.getSharedPreferences("app", Context.MODE_PRIVATE))

    private var onboardingState by mutableStateOf(store.getBoolean(ONBOARDING, false))
    private var modeState by mutableStateOf(enumOf(MODE, ThemeMode.Light))
    private var themeState by mutableStateOf(ThemeOption.fromId(store.getString(THEME, null).orEmpty()))
    private var heroState by mutableStateOf(
        RouterArtId.find(store.getString(HERO, null)) ?: RouterArtId.Rezus,
    )
    private var splashState by mutableStateOf(enumOf(SPLASH, DefaultSplashConcept))
    private var askState by mutableStateOf(store.getBoolean(ASK, false))
    private var recentState by mutableStateOf(
        store.getString(RECENTS, null).orEmpty().split('\n').filter { it.isNotEmpty() },
    )
    private var iconsVersion by mutableStateOf(0)
    private var checkUpdatesState by mutableStateOf(store.getBoolean(UPDATES, true))

    override var checkUpdates: Boolean
        get() = checkUpdatesState
        set(value) {
            checkUpdatesState = value
            store.edit().putBoolean(UPDATES, value).apply()
        }

    override var lastUpdateCheck: Long
        get() = store.getLong(UPDATE_CHECKED, 0L)
        set(value) = store.edit().putLong(UPDATE_CHECKED, value).apply()

    override var skippedUpdate: Int
        get() = store.getInt(UPDATE_SKIPPED, 0)
        set(value) = store.edit().putInt(UPDATE_SKIPPED, value).apply()

    var onboardingDone: Boolean
        get() = onboardingState
        set(value) {
            onboardingState = value
            store.edit().putBoolean(ONBOARDING, value).apply()
        }

    /** Debug builds only: which splash to play, to compare them on a phone. */
    var splash: SplashConcept
        get() = splashState
        set(value) {
            splashState = value
            store.edit().putString(SPLASH, value.name).apply()
        }

    /** The picture of [hero] as the start page and the splash draw it. */
    val heroImage: Int get() = if (hero == RouterArtId.Rezus) HeroRouterImage else hero.drawableRes

    /** Light by default (the owner's default is Light Sky). */
    var mode: ThemeMode
        get() = modeState
        set(value) {
            modeState = value
            store.edit().putString(MODE, value.name).apply()
        }

    var theme: ThemeOption
        get() = themeState
        set(value) {
            themeState = value
            store.edit().putString(THEME, value.id).apply()
        }

    /** The router on the start page. */
    var hero: RouterArtId
        get() = heroState
        set(value) {
            heroState = value
            store.edit().putString(HERO, value.id).apply()
        }

    var askBeforeSavedSignIn: Boolean
        get() = askState
        set(value) {
            askState = value
            store.edit().putBoolean(ASK, value).apply()
        }

    /** Addresses opened before, newest first. */
    val recents: List<String> get() = recentState

    fun recordOpened(address: String) {
        recentState = Addresses.recorded(recentState, address)
        store.edit().putString(RECENTS, recentState.joinToString("\n")).apply()
    }

    fun clearRecents() {
        recentState = emptyList()
        store.edit().remove(RECENTS).apply()
    }

    /** The picture the user chose for a saved router. */
    fun icon(routerId: String): RouterImage {
        iconsVersion // observed
        return routerImageOf(store.getString(ICON + routerId, null))
    }

    fun setIcon(routerId: String, icon: RouterImage?) {
        store.edit().apply {
            if (icon == null) remove(ICON + routerId) else putString(ICON + routerId, icon.id)
        }.apply()
        iconsVersion++
    }

    /** One-time hints of the router view. */
    fun takeHint(name: String): Boolean {
        if (store.getBoolean(HINT + name, false)) return false
        store.edit().putBoolean(HINT + name, true).apply()
        return true
    }

    private inline fun <reified T : Enum<T>> enumOf(key: String, default: T): T {
        val name = store.getString(key, null)
        return enumValues<T>().firstOrNull { it.name == name } ?: default
    }

    private companion object {
        const val ONBOARDING = "onboarding.done"
        const val MODE = "theme.mode"
        const val THEME = "theme.option"
        const val HERO = "theme.hero"
        const val ASK = "signin.ask"
        const val SPLASH = "debug.splash"
        const val RECENTS = "recents"
        const val ICON = "icon."
        const val HINT = "hint."
        const val UPDATES = "update.check"
        const val UPDATE_CHECKED = "update.checked"
        const val UPDATE_SKIPPED = "update.skipped"
    }
}
