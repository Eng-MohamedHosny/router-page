package io.github.engmohamedhosny.routerpage.ui.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabsModelTest {

    private fun open(model: TabsModel): TabsModel = model.newTab()!!

    @Test
    fun `four tabs, two on a low-RAM phone`() {
        assertEquals(4, TabsModel.limitFor(lowRam = false))
        assertEquals(2, TabsModel.limitFor(lowRam = true))

        var model = TabsModel.initial(2)
        model = open(model)
        assertTrue(model.atLimit)
        assertNull(model.newTab())
        assertEquals(2, model.tabs.size)
    }

    @Test
    fun `a new tab is shown and ids are never reused`() {
        val model = open(open(TabsModel.initial(4)))
        assertEquals(listOf(1, 2, 3), model.tabs.map { it.id })
        assertEquals(3, model.selectedId)
        assertEquals(listOf(1, 2, 4), open(model.close(3)).tabs.map { it.id })
    }

    @Test
    fun `closing the shown tab shows its neighbour, and the last one leaves a start tab`() {
        var model = open(open(TabsModel.initial(4))).select(2)
        model = model.close(2)
        assertEquals(3, model.selectedId)
        // closing another tab keeps the shown one
        assertEquals(3, model.close(1).selectedId)

        val only = model.close(1).close(3)
        assertEquals(1, only.tabs.size)
        assertNull(only.selected.target)
        assertEquals(only.tabs.single().id, only.selectedId)
        assertTrue(only.selectedId > 3)
    }

    @Test
    fun `a tab keeps what it was asked to open`() {
        val target = TabTarget("http://192.168.1.1", "r1")
        val model = TabsModel.initial(4).setTarget(1, target)
        assertEquals(target, model.selected.target)
        assertNotNull(model.newTab(target))
        assertNull(model.setTarget(1, null).selected.target)
    }

    @Test
    fun `the least recently used tabs are discarded, never the shown or a busy one`() {
        var model = open(open(open(TabsModel.initial(4))))
        // used in the order 2, 1, 3, with 4 shown last
        model = model.select(2).select(1).select(3).select(4)
        val live = setOf(1, 2, 3, 4)
        assertEquals(listOf(2), model.toDiscard(live, maxLive = 3))
        assertEquals(listOf(2, 1, 3), model.toDiscard(live, maxLive = 1))
        assertEquals(listOf(1), model.toDiscard(live, maxLive = 3, busy = setOf(2)))
        assertEquals(emptyList<Int>(), model.toDiscard(setOf(1, 4), maxLive = 3))
        // a tab with no WebView is not a candidate
        assertEquals(listOf(1), model.toDiscard(setOf(1, 3, 4), maxLive = 2))
    }

    @Test
    fun `selecting a tab that is gone changes nothing`() {
        val model = TabsModel.initial(4)
        assertEquals(model, model.select(9))
        assertEquals(model, model.close(9))
    }
}
