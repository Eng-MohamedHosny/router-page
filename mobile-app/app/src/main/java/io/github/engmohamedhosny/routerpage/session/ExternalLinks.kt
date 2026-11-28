package io.github.engmohamedhosny.routerpage.session

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.engmohamedhosny.routerpage.RpLog

/** Leaving the app: for other apps, and for public links in the system browser. */
object ExternalLinks {

    fun isWeb(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase()
        return scheme == "http" || scheme == "https"
    }

    /** Starts another app. False when there is none, or it refused. */
    fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * Opens a public http(s) link in the browser; call it only after the user confirmed. Anything
     * else is ignored.
     *
     * @return false when no browser could be started
     */
    fun open(uri: Uri, start: (Intent) -> Boolean): Boolean {
        if (!isWeb(uri)) return true
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val started = start(intent)
        RpLog.event(if (started) "nav.external_opened" else "nav.external_no_browser")
        return started
    }
}
