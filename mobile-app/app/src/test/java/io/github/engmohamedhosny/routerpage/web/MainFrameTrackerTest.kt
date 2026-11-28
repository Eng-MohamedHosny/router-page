package io.github.engmohamedhosny.routerpage.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainFrameTrackerTest {
    private val frame = MainFrameTracker()

    @Test
    fun theCommittedPageIsCurrentWithoutAChallenge() {
        assertNull(frame.currentUrl)
        frame.requested("http://192.168.1.250/")
        assertNull(frame.currentUrl)
        assertTrue(frame.isLoaded)
        frame.started("https://192.168.1.250/")
        assertFalse(frame.isLoaded)
        assertEquals("https://192.168.1.250/", frame.currentUrl)
        frame.finished("https://192.168.1.250/")
        assertTrue(frame.isLoaded)
        frame.historyChanged("https://192.168.1.250/home")
        assertEquals("https://192.168.1.250/home", frame.currentUrl)
    }

    @Test
    fun duringAChallengeTheUrlBeingLoadedIsCurrent() {
        frame.requested("http://192.168.1.1/")
        // the redirect is only seen as a new request
        frame.requested("https://192.168.1.1/")
        frame.challengeOpened()
        assertEquals("https://192.168.1.1/", frame.currentUrl)
        frame.challengeAnswered()
        assertNull(frame.currentUrl)
    }

    @Test
    fun aLateEventOfThePreviousSchemeDoesNotHideANewerRequest() {
        frame.requested("https://192.168.1.1/")
        frame.started("https://192.168.1.1/")
        // the page sends itself to plain http, and only then finishes
        frame.requested("http://192.168.1.1/admin")
        frame.finished("https://192.168.1.1/")
        frame.challengeOpened()
        assertEquals("http://192.168.1.1/admin", frame.currentUrl)
    }

    @Test
    fun aChallengeAfterTheLoadIsAboutTheCommittedPage() {
        frame.requested("http://192.168.1.1:80/")
        frame.started("http://192.168.1.1/")
        frame.finished("http://192.168.1.1/")
        frame.challengeOpened()
        assertEquals("http://192.168.1.1/", frame.currentUrl)
    }

    @Test
    fun aFailedLoadIsNoLongerPending() {
        frame.started("http://192.168.1.1/")
        frame.finished("http://192.168.1.1/")
        frame.requested("https://192.168.1.1/")
        frame.failed("https://192.168.1.1/")
        frame.challengeOpened()
        assertEquals("http://192.168.1.1/", frame.currentUrl)
    }

    @Test
    fun challengesAreCounted() {
        frame.requested("https://192.168.1.1/")
        frame.challengeOpened()
        frame.challengeOpened()
        frame.challengeAnswered()
        assertEquals("https://192.168.1.1/", frame.currentUrl)
        frame.challengeAnswered()
        frame.challengeAnswered()
        assertNull(frame.currentUrl)
    }
}
