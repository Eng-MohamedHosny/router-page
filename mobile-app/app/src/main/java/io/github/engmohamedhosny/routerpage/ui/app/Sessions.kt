package io.github.engmohamedhosny.routerpage.ui.app

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.signin.PinControl
import io.github.engmohamedhosny.routerpage.web.RouterWebView
import io.github.engmohamedhosny.routerpage.web.SessionWipe

/** What to remove before a router is opened, or after it was left. */
enum class WipeScope {
    /** no other router is open: everything, as with a single window */
    Everything,

    /** other routers are open: only what belongs to this host, so they stay signed in */
    Host,

    /** the same router is open in another tab: the session is shared */
    Nothing,
}

/**
 * The cookie jar and the storage are shared by every WebView, so "wipe on close or switch"
 * (plan §5) depends on what else is open. [others] are the other tabs' targets.
 */
fun wipeBeforeOpening(next: TabTarget, others: List<TabTarget>): WipeScope = when {
    others.isEmpty() -> WipeScope.Everything
    others.any { it.routerId == next.routerId && hostOf(it.url) == hostOf(next.url) } -> WipeScope.Nothing
    else -> WipeScope.Host
}

fun wipeAfterLeaving(left: TabTarget, others: List<TabTarget>): WipeScope = when {
    others.isEmpty() -> WipeScope.Everything
    others.any { hostOf(it.url) == hostOf(left.url) } -> WipeScope.Nothing
    else -> WipeScope.Host
}

fun hostOf(url: String): String = Origin.of(url)?.host.orEmpty()

object Wipes {
    /** [view] null: a throwaway WebView is made for the calls that need one. */
    suspend fun everything(context: Context, view: WebView?) {
        val target = view ?: RouterWebView.create(context)
        try {
            SessionWipe.run(context.applicationContext, target)
        } finally {
            if (view == null) RouterWebView.destroySafely(target)
        }
    }

    /** Expires the cookies of one host and drops its web storage. */
    fun host(host: String) {
        if (host.isEmpty()) return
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

/**
 * The proxy holds one pin per router address. Two tabs may sign in to the same address at once, so
 * the pin goes only when the last of them is done.
 */
class SharedPin(private val proxy: PinControl) : PinControl {
    private val armed = HashMap<Pair<String, Int>, Int>()

    override fun arm(ip: String, port: Int, certSha256: ByteArray) {
        proxy.arm(ip, port, certSha256)
        armed[ip to port] = (armed[ip to port] ?: 0) + 1
    }

    override fun disarm(ip: String, port: Int) {
        val left = (armed[ip to port] ?: 0) - 1
        if (left > 0) {
            armed[ip to port] = left
        } else {
            armed.remove(ip to port)
            proxy.disarm(ip, port)
        }
    }
}
