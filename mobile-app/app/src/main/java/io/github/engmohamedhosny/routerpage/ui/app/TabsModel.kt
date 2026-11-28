package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.session.RouterTarget

/** What a tab was asked to open. */
typealias TabTarget = RouterTarget

/** One tab. A null [target] is the start page. */
data class TabEntry(val id: Int, val target: TabTarget? = null)

/**
 * Which tabs exist, which one is shown, and how recently each was used. Immutable; the WebViews
 * live elsewhere, keyed by [TabEntry.id].
 */
data class TabsModel(
    val tabs: List<TabEntry>,
    val selectedId: Int,
    val limit: Int,
    private val nextId: Int,
    /** tab ids, least recently selected first */
    private val recency: List<Int>,
) {
    val selected: TabEntry get() = tabs.first { it.id == selectedId }

    val atLimit: Boolean get() = tabs.size >= limit

    /** A new start tab, selected. Null at the limit. */
    fun newTab(target: TabTarget? = null): TabsModel? {
        if (atLimit) return null
        val entry = TabEntry(nextId, target)
        return copy(tabs = tabs + entry, selectedId = entry.id, nextId = nextId + 1, recency = recency + entry.id)
    }

    fun select(id: Int): TabsModel =
        if (tabs.none { it.id == id }) this else copy(selectedId = id, recency = recency - id + id)

    /** Closing the shown tab shows its neighbour; closing the last one leaves a fresh start tab. */
    fun close(id: Int): TabsModel {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return this
        val rest = tabs.filterNot { it.id == id }
        if (rest.isEmpty()) {
            return copy(tabs = listOf(TabEntry(nextId)), selectedId = nextId, nextId = nextId + 1, recency = listOf(nextId))
        }
        val without = copy(tabs = rest, recency = recency - id)
        return if (id != selectedId) without else without.select(rest[index.coerceAtMost(rest.lastIndex)].id)
    }

    /** [before] a close, as it was; ids handed out since stay used. */
    fun reopened(before: TabsModel): TabsModel = before.copy(nextId = maxOf(nextId, before.nextId))

    /** What the tab [id] shows from now on; null is the start page. */
    fun setTarget(id: Int, target: TabTarget?): TabsModel =
        copy(tabs = tabs.map { if (it.id == id) it.copy(target = target) else it })

    /**
     * Which live tabs to discard so that at most [maxLive] keep a WebView: the least recently used
     * first, never the shown one and never one in [busy] (a sign-in in progress).
     */
    fun toDiscard(live: Set<Int>, maxLive: Int, busy: Set<Int> = emptySet()): List<Int> {
        val excess = live.size - maxLive
        if (excess <= 0) return emptyList()
        return recency.filter { it in live && it != selectedId && it !in busy }.take(excess)
    }

    companion object {
        fun initial(limit: Int): TabsModel = TabsModel(listOf(TabEntry(1)), 1, limit, 2, listOf(1))

        /** The owner's limits (design brief): 4 tabs, 2 on low-RAM phones. */
        fun limitFor(lowRam: Boolean): Int = if (lowRam) 2 else 4

        /** How many WebViews stay alive; the other tabs reload when shown again. */
        fun maxLiveFor(lowRam: Boolean): Int = if (lowRam) 1 else 3
    }
}
