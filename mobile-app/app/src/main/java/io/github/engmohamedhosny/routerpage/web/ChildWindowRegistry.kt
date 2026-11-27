package io.github.engmohamedhosny.routerpage.web

/**
 * Pure lifecycle & concurrency-cap manager for `window.open` child windows (cap of 2).
 *
 * Ensures every closed window is destroyed at most once and frees its slot for future popups.
 */
class ChildWindowRegistry<T>(
    private val maxOpen: Int = DEFAULT_MAX_OPEN,
) {
    private val open = ArrayList<T>(maxOpen)

    val count: Int get() = open.size

    fun canOpen(): Boolean = open.size < maxOpen

    /** Adds [window] if below [maxOpen]. Returns false if the cap has been reached. */
    fun add(window: T): Boolean {
        if (!canOpen()) return false
        open.add(window)
        return true
    }

    /** Removes [window] if present, returning true iff it was actually open (prevents double-destroy). */
    fun remove(window: T): Boolean = open.remove(window)

    /** Removes the first window matching [predicate] and returns it, or null if none matched. */
    fun removeFirst(predicate: (T) -> Boolean): T? {
        val index = open.indexOfFirst(predicate)
        if (index < 0) return null
        return open.removeAt(index)
    }

    /** Drains and returns all currently open windows so the caller can destroy them. */
    fun drainAll(): List<T> {
        val copy = open.toList()
        open.clear()
        return copy
    }

    companion object {
        const val DEFAULT_MAX_OPEN = 2
    }
}
