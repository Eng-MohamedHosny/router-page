package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutLinkAction
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsSection

/** The full-screen places of the app. [Browser] is the current tab: its start page or its router. */
sealed interface AppScreen {
    data object Splash : AppScreen

    data object Onboarding : AppScreen

    data object Browser : AppScreen

    data object Tabs : AppScreen

    data object Routers : AppScreen

    /** [routerId] null adds a router, with [address] prefilled when it came from a page. */
    data class AddEdit(val routerId: String?, val address: String = "") : AppScreen

    data object Settings : AppScreen

    data object Appearance : AppScreen

    data object Security : AppScreen

    data object About : AppScreen

    data object General : AppScreen

    data object Help : AppScreen

    data object Privacy : AppScreen

    data object Licences : AppScreen
}

/** The page a Settings row opens; null for "My routers", which has its own way in. */
fun screenFor(section: SettingsSection): AppScreen? = when (section) {
    SettingsSection.General -> AppScreen.General
    SettingsSection.Appearance -> AppScreen.Appearance
    SettingsSection.Security, SettingsSection.SavedSignIns -> AppScreen.Security
    SettingsSection.MyRouters -> null
    SettingsSection.About -> AppScreen.About
}

/**
 * The page an About row opens; null for the welcome tour, which starts over at its first step, and
 * for the update check, which opens no page.
 */
fun screenFor(action: AboutLinkAction): AppScreen? = when (action) {
    AboutLinkAction.CheckForUpdates -> null
    AboutLinkAction.HelpAndFeedback -> AppScreen.Help
    AboutLinkAction.ShowWelcomeTour -> null
    AboutLinkAction.Privacy -> AppScreen.Privacy
    AboutLinkAction.OpenSourceLicences -> AppScreen.Licences
}

/** App-wide sheets and dialogs. Back closes them before anything else. */
sealed interface AppOverlay {
    data object Menu : AppOverlay

    data object Diagnostics : AppOverlay

    data object Scan : AppOverlay

    data class ConfirmRemove(val routerId: String) : AppOverlay
}

/** A small back stack. No library: the screens are few and carry at most an id. */
class Navigator(start: AppScreen = AppScreen.Splash) {
    var stack: List<AppScreen> by mutableStateOf(listOf(start))
        private set

    var overlay: AppOverlay? by mutableStateOf(null)

    val current: AppScreen get() = stack.last()

    /** Goes to [screen], on top of what is shown. Going where we are already does nothing. */
    fun push(screen: AppScreen) {
        overlay = null
        if (current != screen) stack = stack + screen
    }

    /** Drops everything and starts over at [screen] (after the splash and the onboarding). */
    fun replaceAll(screen: AppScreen) {
        overlay = null
        stack = listOf(screen)
    }

    /** Back to the browser, whatever was opened on top of it. */
    fun toBrowser() = replaceAll(AppScreen.Browser)

    /** Returns false at the root. */
    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack = stack.dropLast(1)
        return true
    }
}

/** What is open right now, as far as the system back button cares. */
data class BackState(
    val screen: AppScreen,
    val canPop: Boolean,
    val overlay: AppOverlay? = null,
    /** the address bar is being typed in */
    val addressEditing: Boolean = false,
    /** the router menu sheet of My routers */
    val routerMenuOpen: Boolean = false,
    /** the onboarding is past its first step */
    val onboardingCanGoBack: Boolean = false,
    // the rest belongs to the current tab and counts only on the browser screen
    /** the external link or save file dialog */
    val tabDialog: Boolean = false,
    val signInQuestion: Boolean = false,
    val httpAuth: Boolean = false,
    val popup: Boolean = false,
    val popupCanGoBack: Boolean = false,
    val findOpen: Boolean = false,
    /** the tab shows a router, not the start page */
    val routerOpen: Boolean = false,
    val webCanGoBack: Boolean = false,
)

enum class BackAction {
    CloseOverlay,
    CancelAddressEdit,
    CloseRouterMenu,
    DismissTabDialog,
    DenySignIn,
    CancelHttpAuth,
    PopupBack,
    ClosePopup,
    CloseFind,
    OnboardingBack,
    PopScreen,
    WebBack,
    LeaveRouter,
    Exit,
}

/** Sheets and dialogs close first, then the address bar, screens, web history and the router. */
fun backAction(s: BackState): BackAction = when {
    s.overlay != null -> BackAction.CloseOverlay
    s.addressEditing -> BackAction.CancelAddressEdit
    s.screen == AppScreen.Browser -> when {
        s.tabDialog -> BackAction.DismissTabDialog
        s.httpAuth -> BackAction.CancelHttpAuth
        s.signInQuestion -> BackAction.DenySignIn
        s.popup -> if (s.popupCanGoBack) BackAction.PopupBack else BackAction.ClosePopup
        s.findOpen -> BackAction.CloseFind
        s.routerOpen -> if (s.webCanGoBack) BackAction.WebBack else BackAction.LeaveRouter
        s.canPop -> BackAction.PopScreen
        else -> BackAction.Exit
    }
    s.routerMenuOpen -> BackAction.CloseRouterMenu
    s.screen == AppScreen.Onboarding && s.onboardingCanGoBack -> BackAction.OnboardingBack
    s.canPop -> BackAction.PopScreen
    else -> BackAction.Exit
}
