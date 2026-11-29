package io.github.engmohamedhosny.routerpage.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scheduling rules: once a day, "Later", and the switch. */
class UpdateControllerTest {

    private class MemoryStore(
        override var checkUpdates: Boolean = true,
        override var lastUpdateCheck: Long = 0L,
        override var skippedUpdate: Int = 0,
    ) : UpdateStore

    private val day = UpdateSchedule.INTERVAL_MS
    private var time = 1_000_000_000_000L
    private var checks = 0
    private var answer: UpdateResult = UpdateResult.Available(info(9))

    private fun info(code: Int) = UpdateInfo("0.$code", code, "", "https://a.invalid/a.apk", "https://a.invalid/")

    private fun controller(store: UpdateStore, check: suspend () -> UpdateResult = { checks++; answer }) =
        UpdateController(store, CoroutineScope(Dispatchers.Unconfined), check) { time }

    @Test
    fun due_after_a_day_never_with_the_switch_off() {
        assertTrue(UpdateSchedule.isDue(true, 0L, time))
        assertFalse(UpdateSchedule.isDue(true, time, time + day - 1))
        assertTrue(UpdateSchedule.isDue(true, time, time + day))
        // the clock was set back
        assertTrue(UpdateSchedule.isDue(true, time, time - 1))
        assertFalse(UpdateSchedule.isDue(false, 0L, time))
    }

    @Test
    fun the_start_check_runs_at_most_once_a_day_even_after_a_failure() {
        val store = MemoryStore()
        answer = UpdateResult.Failed
        controller(store).checkOnStart()
        assertEquals(1, checks)
        assertEquals(time, store.lastUpdateCheck)

        time += day - 1
        controller(store).checkOnStart()
        assertEquals(1, checks)

        time += 1
        controller(store).checkOnStart()
        assertEquals(2, checks)
    }

    @Test
    fun with_the_switch_off_nothing_runs() {
        val store = MemoryStore(checkUpdates = false)
        val updates = controller(store)
        updates.checkOnStart()
        assertEquals(0, checks)
        assertEquals(0L, store.lastUpdateCheck)
        assertNull(updates.offer)
    }

    @Test
    fun turning_the_switch_off_takes_the_offer_and_a_pending_answer_away() {
        val shown = controller(MemoryStore())
        shown.checkOnStart()
        assertEquals(info(9), shown.offer)
        shown.enabled = false
        assertNull(shown.offer)

        val pending = CompletableDeferred<UpdateResult>()
        val waiting = controller(MemoryStore()) { pending.await() }
        waiting.checkOnStart()
        waiting.enabled = false
        pending.complete(UpdateResult.Available(info(9)))
        assertNull(waiting.offer)
    }

    @Test
    fun later_skips_that_version_but_not_the_next_one() {
        val store = MemoryStore()
        val updates = controller(store)
        updates.checkOnStart()
        updates.later()
        assertNull(updates.offer)
        assertEquals(9, store.skippedUpdate)

        time += day
        updates.checkOnStart()
        assertNull(updates.offer)

        time += day
        answer = UpdateResult.Available(info(10))
        updates.checkOnStart()
        assertEquals(info(10), updates.offer)
    }

    @Test
    fun closing_without_an_answer_skips_nothing() {
        val store = MemoryStore()
        val updates = controller(store)
        updates.checkOnStart()
        updates.dismiss()
        assertNull(updates.offer)
        assertEquals(0, store.skippedUpdate)
    }

    @Test
    fun asking_ignores_the_day_and_the_skip() {
        val store = MemoryStore(lastUpdateCheck = time, skippedUpdate = 9)
        val updates = controller(store)
        val results = mutableListOf<UpdateResult>()
        updates.checkNow { results += it }
        assertEquals(info(9), updates.offer)
        assertEquals(listOf(answer), results)

        updates.dismiss()
        answer = UpdateResult.UpToDate
        updates.checkNow { results += it }
        answer = UpdateResult.Failed
        updates.checkNow { results += it }
        assertEquals(listOf(UpdateResult.UpToDate, UpdateResult.Failed), results.drop(1))
        assertNull(updates.offer)
        assertEquals(3, checks)
    }
}
