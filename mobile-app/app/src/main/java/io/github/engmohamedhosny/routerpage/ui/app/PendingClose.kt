package io.github.engmohamedhosny.routerpage.ui.app

/**
 * The one closed tab that can still come back ("Undo"). It is out of the tabs, but what it holds
 * is ended only by [commit]: when the undo time is up, when another tab is closed, or when anything
 * else is done with the tabs. Each item is ended exactly once, or given back and never ended.
 *
 * @param end ends the item for good (the tab's router session: close, wipe, HTTP auth disarm)
 */
class PendingClose<T : Any>(private val end: (T) -> Unit) {
    private var entry: Pair<TabsModel, T>? = null

    val isPending: Boolean get() = entry != null

    /** [item] was just closed out of [before]; whatever was pending is ended first. */
    fun hold(before: TabsModel, item: T) {
        commit()
        entry = before to item
    }

    /** The tabs as they were, with the item given back. Null when there is nothing to undo. */
    fun undo(now: TabsModel): Pair<TabsModel, T>? {
        val (before, item) = entry ?: return null
        entry = null
        return now.reopened(before) to item
    }

    fun commit() {
        val (_, item) = entry ?: return
        entry = null
        end(item)
    }
}
