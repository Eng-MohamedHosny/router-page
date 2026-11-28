package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.OnboardingUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Closing a tab with "Undo": what is ended, when, and what comes back. */
class PendingCloseTest {

    private val ended = ArrayList<String>()
    private val pending = PendingClose<String> { ended.add(it) }

    private fun threeTabs(): TabsModel = TabsModel.initial(4)
        .setTarget(1, TabTarget("http://192.168.1.1", "r1"))
        .newTab(TabTarget("http://192.168.1.3"))!!
        .newTab()!!

    @Test
    fun `a closed tab is ended only once it can no longer come back`() {
        val before = threeTabs()
        pending.hold(before, "tab 2")
        assertTrue(pending.isPending)
        assertTrue(ended.isEmpty())

        pending.commit()
        pending.commit()
        assertEquals(listOf("tab 2"), ended)
        assertFalse(pending.isPending)
        assertNull(pending.undo(before.close(2)))
    }

    @Test
    fun `undo gives the tab and its place back and ends nothing`() {
        val before = threeTabs().select(2)
        val after = before.close(2)
        pending.hold(before, "tab 2")

        val (restored, item) = pending.undo(after)!!
        assertEquals("tab 2", item)
        assertEquals(before.tabs, restored.tabs)
        assertEquals(2, restored.selectedId)
        pending.commit()
        assertTrue(ended.isEmpty())
    }

    @Test
    fun `closing another tab ends the one before it`() {
        val before = threeTabs()
        pending.hold(before, "tab 2")
        pending.hold(before.close(2), "tab 3")
        assertEquals(listOf("tab 2"), ended)

        val (restored, item) = pending.undo(before.close(2).close(3))!!
        assertEquals("tab 3", item)
        assertEquals(listOf(1, 3), restored.tabs.map { it.id })
    }

    @Test
    fun `undoing the last tab drops the fresh one, and its id stays used`() {
        val before = TabsModel.initial(4).setTarget(1, TabTarget("http://192.168.1.1"))
        val after = before.close(1)
        val fresh = after.tabs.single().id
        pending.hold(before, "tab 1")

        val (restored, _) = pending.undo(after)!!
        assertEquals(listOf(1), restored.tabs.map { it.id })
        assertTrue(restored.newTab()!!.selectedId > fresh)
    }

    @Test
    fun `what onboarding holds never prints the password`() {
        val state = OnboardingUiState(rememberSignIn = true, user = "admin", password = "s3cret-pass")
        assertFalse(state.toString().contains("s3cret-pass"))
        assertFalse(state.copy(passwordVisible = true).toString().contains("s3cret-pass"))
    }
}
