package io.github.engmohamedhosny.routerpage.session

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.SessionWipe
import io.github.engmohamedhosny.routerpage.web.Shims

/*
 * What keeps one router's session away from the next, in one place: how a router WebView is made
 * and what is removed between routers. Nothing else in the app creates a router WebView or calls
 * [SessionWipe] (plan §5), so a change to either (another wipe, WebView profiles) lands here.
 * Every wipe also disarms the HTTP auth gate (plan §18): Chromium's own auth cache has no wipe.
 */

object RouterWebViews {
    /** A hardened WebView for router pages, with the shims, before anything is set on it. */
    fun create(context: Context): WebView {
        val view = RouterWebView.create(context)
        Shims.install(context.applicationContext, view)
        return view
    }

    fun destroy(view: WebView) {
        view.setDownloadListener(null)
        RouterWebView.destroySafely(view)
    }
}

/** What to remove before a router is opened, or after it was left. */
enum class WipeScope {
    /** no other router is open: everything, as with a single window */
    Everything,

    /** other routers are open: only what belongs to this host, so they stay signed in */
    Host,

    /** the same router is open elsewhere: the session is shared */
    Nothing,
}

/**
 * The cookie jar and the storage are shared by every WebView, so "wipe on close or switch"
 * (plan §5) depends on what else is open. [others] are the other open targets.
 */
fun wipeBeforeOpening(next: RouterTarget, others: List<RouterTarget>): WipeScope = when {
    others.isEmpty() -> WipeScope.Everything
    others.any { it.routerId == next.routerId && hostOf(it.url) == hostOf(next.url) } -> WipeScope.Nothing
    else -> WipeScope.Host
}

fun wipeAfterLeaving(left: RouterTarget, others: List<RouterTarget>): WipeScope = when {
    others.isEmpty() -> WipeScope.Everything
    others.any { hostOf(it.url) == hostOf(left.url) } -> WipeScope.Nothing
    else -> WipeScope.Host
}

/** One host whose cookies, storage and HTTP auth should be cleared, plus any non-default ports. */
data class HostWipe(val host: String, val ports: Set<Int> = emptySet())

/**
 * What must be wiped when one session opens [next], optionally replacing [previous] in the same
 * tab, while [others] are open in other tabs (plan §5, §18).
 */
sealed interface OpenWipePlan {
    /** No other router is open: run the full wipe (also disarms every HTTP auth host). */
    data object Everything : OpenWipePlan

    /**
     * Other routers are open: wipe only these hosts (deduplicated, leaving host first if not still
     * open elsewhere, then opening host if not shared with another tab).
     */
    data class Hosts(val targets: List<HostWipe>) : OpenWipePlan
}

/**
 * Decides what to wipe when a session opens [next], optionally switching away from [previous],
 * while [others] remain open in other tabs.
 *
 * Switching routers inside a tab while other tabs stay open must wipe the previous router's host
 * (cookies, web storage and §18 HTTP auth disarm/closeTunnels) unless another tab still has that
 * host open, as well as the new host unless another tab shares the same saved router.
 */
fun wipeForOpen(
    next: RouterTarget,
    previous: RouterTarget?,
    others: List<RouterTarget>,
): OpenWipePlan {
    if (others.isEmpty()) return OpenWipePlan.Everything
    val byHost = LinkedHashMap<String, LinkedHashSet<Int>>()
    fun add(target: RouterTarget) {
        val host = hostOf(target.url)
        if (host.isEmpty()) return
        val ports = byHost.getOrPut(host) { LinkedHashSet() }
        nonDefaultPortOf(target.url)?.let { ports += it }
    }
    if (previous != null && wipeAfterLeaving(previous, others) == WipeScope.Host) {
        add(previous)
    }
    if (wipeBeforeOpening(next, others) == WipeScope.Host) {
        add(next)
    }
    return OpenWipePlan.Hosts(byHost.entries.map { (host, ports) -> HostWipe(host, ports.toSet()) })
}

internal fun nonDefaultPortOf(url: String): Int? {
    val origin = Origin.of(url) ?: return null
    return origin.port.takeIf { it != Origin.defaultPort(origin.scheme) }
}

/**
 * Whether the HTTP auth of [left] stays in use: another session has the same router open. Stricter
 * than the cookies' rule: another router at the same address does not count.
 */
fun sharesAuth(left: RouterTarget, others: List<RouterTarget>): Boolean =
    others.any { it.routerId == left.routerId && hostOf(it.url) == hostOf(left.url) }

object Wipes {
    /** [view] null: a throwaway WebView is made for the calls that need one. */
    suspend fun everything(context: Context, view: WebView?, httpAuth: HttpAuthGate) {
        // at once, before anything that suspends
        httpAuth.disarmAll()
        val target = view ?: RouterWebView.create(context)
        try {
            SessionWipe.run(context.applicationContext, target)
        } finally {
            if (view == null) RouterWebView.destroySafely(target)
        }
    }

    /** Disarms one host (and drops its tunnels), expires its cookies and drops its web storage. */
    fun host(host: String, httpAuth: HttpAuthGate, ports: Collection<Int> = emptyList()) {
        if (host.isEmpty()) return
        httpAuth.disarm(host)
        val name = if (':' in host) "[$host]" else host
        val cookies = CookieManager.getInstance()
        val storage = WebStorage.getInstance()
        for (scheme in listOf("http", "https")) {
            val url = "$scheme://$name/"
            val present = cookies.getCookie(url).orEmpty()
            for (cookie in present.split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }) {
                val secure = if (scheme == "https") "; Secure" else ""
                cookies.setCookie(url, "$cookie=; Max-Age=0; Path=/$secure")
            }
            storage.deleteOrigin("$scheme://$name")
            for (port in ports) {
                if (port > 0) storage.deleteOrigin("$scheme://$name:$port")
            }
        }
        cookies.flush()
    }
}
