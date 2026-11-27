package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class RenderCrashRecoveryTest {

    @Test
    fun `reloads the last URL at most once until a load finishes cleanly or a new URL is requested`() {
        val recovery = RenderCrashRecovery()
        assertEquals(Action.NoUrl, recovery.onRenderProcessGone())

        recovery.onLoadRequested("https://192.168.1.1/login")
        assertEquals(Action.ReloadOnce("https://192.168.1.1/login"), recovery.onRenderProcessGone())
        // Crashing again on the reloaded URL does not loop infinitely.
        assertEquals(Action.Exhausted, recovery.onRenderProcessGone())

        // Once the page finishes cleanly, one-shot reload is re-armed.
        recovery.onPageFinished("https://192.168.1.1/login")
        assertEquals(Action.ReloadOnce("https://192.168.1.1/login"), recovery.onRenderProcessGone())

        // Explicit new URL also re-arms.
        recovery.onLoadRequested("http://192.168.1.250/")
        assertEquals(Action.ReloadOnce("http://192.168.1.250/"), recovery.onRenderProcessGone())
    }

    @Test
    fun `about blank does not overwrite last URL`() {
        val recovery = RenderCrashRecovery()
        recovery.onLoadRequested("http://192.168.1.1/")
        recovery.onNavigationStarted("about:blank")
        assertEquals(Action.ReloadOnce("http://192.168.1.1/"), recovery.onRenderProcessGone())
    }
}
