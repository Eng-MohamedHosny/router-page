package io.github.engmohamedhosny.routerpage.session

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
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

    /** Disarms one host, expires its cookies and drops its web storage. */
    fun host(host: String, httpAuth: HttpAuthGate) {
        if (host.isEmpty()) return
        httpAuth.disarm(host)
        val name = if (':' in host) "[$host]" else host
        val cookies = CookieManager.getInstance()
        for (scheme in listOf("http", "https")) {
            val url = "$scheme://$name/"
            val present = cookies.getCookie(url).orEmpty()
            for (cookie in present.split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }) {
                val secure = if (scheme == "https") "; Secure" else ""
                cookies.setCookie(url, "$cookie=; Max-Age=0; Path=/$secure")
            }
            WebStorage.getInstance().deleteOrigin("$scheme://$name")
        }
        cookies.flush()
    }
}
