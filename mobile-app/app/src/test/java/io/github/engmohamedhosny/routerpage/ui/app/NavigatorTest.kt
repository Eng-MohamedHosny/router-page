package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.ui.screens.settings.AboutLinkAction
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SettingsSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {

    @Test
    fun `screens stack and pop, and the root does not pop`() {
        val nav = Navigator()
        assertEquals(AppScreen.Splash, nav.current)
        nav.replaceAll(AppScreen.Browser)
        assertFalse(nav.pop())

        nav.push(AppScreen.Routers)
        nav.push(AppScreen.AddEdit("r1"))
        assertEquals(AppScreen.AddEdit("r1"), nav.current)
        assertTrue(nav.pop())
        assertEquals(AppScreen.Routers, nav.current)
        nav.toBrowser()
        assertEquals(listOf(AppScreen.Browser), nav.stack)
    }

    @Test
    fun `going where we are adds nothing and every move closes the sheet`() {
        val nav = Navigator(AppScreen.Browser)
        nav.push(AppScreen.Settings)
        nav.overlay = AppOverlay.Menu
        nav.push(AppScreen.Settings)
        assertNull(nav.overlay)
        assertEquals(2, nav.stack.size)
    }

    @Test
    fun `every settings row has its page, except My routers`() {
        val pages = SettingsSection.entries.associateWith(::screenFor)
        assertEquals(AppScreen.General, pages[SettingsSection.General])
        assertEquals(AppScreen.Appearance, pages[SettingsSection.Appearance])
        assertEquals(AppScreen.Security, pages[SettingsSection.Security])
        assertEquals(AppScreen.Security, pages[SettingsSection.SavedSignIns])
        assertEquals(AppScreen.About, pages[SettingsSection.About])
        assertNull(pages[SettingsSection.MyRouters])
    }

    @Test
    fun `about rows open their pages, and the tour is not a page of its own`() {
        assertEquals(AppScreen.Help, screenFor(AboutLinkAction.HelpAndFeedback))
        assertEquals(AppScreen.Privacy, screenFor(AboutLinkAction.Privacy))
        assertEquals(AppScreen.Licences, screenFor(AboutLinkAction.OpenSourceLicences))
        assertNull(screenFor(AboutLinkAction.ShowWelcomeTour))
    }

    @Test
    fun `back from the new pages returns to where they were opened`() {
        for (page in listOf(AppScreen.General, AppScreen.Help, AppScreen.Privacy, AppScreen.Licences)) {
            val nav = Navigator(AppScreen.Browser)
            nav.push(AppScreen.About)
            nav.push(page)
            // what the tab has open underneath does not count here
            val state = BackState(screen = nav.current, canPop = true, routerOpen = true, findOpen = true)
            assertEquals(page.toString(), BackAction.PopScreen, backAction(state))
            assertTrue(nav.pop())
            assertEquals(AppScreen.About, nav.current)
        }
    }

    private val browsing = BackState(screen = AppScreen.Browser, canPop = false, routerOpen = true)

    @Test
    fun `sheets and dialogs close before anything else`() {
        val everything = browsing.copy(
            overlay = AppOverlay.Menu,
            tabDialog = true,
            httpAuth = true,
            signInQuestion = true,
            popup = true,
            findOpen = true,
            webCanGoBack = true,
        )
        assertEquals(BackAction.CloseOverlay, backAction(everything))
        assertEquals(BackAction.DismissTabDialog, backAction(everything.copy(overlay = null)))
        val noDialog = everything.copy(overlay = null, tabDialog = false)
        assertEquals(BackAction.CancelHttpAuth, backAction(noDialog))
        assertEquals(BackAction.DenySignIn, backAction(noDialog.copy(httpAuth = false)))
        val popupOnly = noDialog.copy(httpAuth = false, signInQuestion = false)
        assertEquals(BackAction.ClosePopup, backAction(popupOnly))
        assertEquals(BackAction.PopupBack, backAction(popupOnly.copy(popupCanGoBack = true)))
        assertEquals(BackAction.CloseFind, backAction(popupOnly.copy(popup = false)))
    }

    @Test
    fun `back leaves the address bar before it touches the page`() {
        val typing = browsing.copy(addressEditing = true, webCanGoBack = true, findOpen = true)
        assertEquals(BackAction.CancelAddressEdit, backAction(typing))
        assertEquals(BackAction.CancelAddressEdit, backAction(typing.copy(screen = AppScreen.Routers)))
        assertEquals(BackAction.CloseOverlay, backAction(typing.copy(overlay = AppOverlay.Menu)))
        assertEquals(BackAction.CloseFind, backAction(typing.copy(addressEditing = false)))
    }

    @Test
    fun `then web history, then the start page, then out of the app`() {
        assertEquals(BackAction.WebBack, backAction(browsing.copy(webCanGoBack = true)))
        assertEquals(BackAction.LeaveRouter, backAction(browsing))
        assertEquals(BackAction.Exit, backAction(browsing.copy(routerOpen = false)))
    }

    @Test
    fun `other screens close their menu, step the onboarding back or pop`() {
        val routers = BackState(screen = AppScreen.Routers, canPop = true)
        assertEquals(BackAction.CloseRouterMenu, backAction(routers.copy(routerMenuOpen = true)))
        assertEquals(BackAction.PopScreen, backAction(routers))
        // the tab behind another screen does not count
        assertEquals(BackAction.PopScreen, backAction(routers.copy(findOpen = true, routerOpen = true)))

        val tour = BackState(screen = AppScreen.Onboarding, canPop = false)
        assertEquals(BackAction.OnboardingBack, backAction(tour.copy(onboardingCanGoBack = true)))
        assertEquals(BackAction.Exit, backAction(tour))
        assertEquals(BackAction.PopScreen, backAction(tour.copy(canPop = true)))
    }
}
