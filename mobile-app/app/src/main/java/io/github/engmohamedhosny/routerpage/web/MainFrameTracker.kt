package io.github.engmohamedhosny.routerpage.web

import java.net.URI

/**
 * What one WebView's main frame is showing and what it is loading. WebView has no call that says
 * which URL an HTTP auth challenge belongs to, and `getUrl()` may still name the previous page
 * then, so the client reports every main-frame request, commit and finish here.
 *
 * [requested] may come from a WebView background thread; everything else is the main thread's.
 */
class MainFrameTracker {
    private var committed: String? = null

    @Volatile
    private var pending: String? = null

    private var loading = false
    private var challenges = 0

    /** A main-frame request is on its way: `loadUrl`, a navigation or a redirect. */
    fun requested(url: String) {
        pending = url
    }

    /** `onPageStarted` */
    fun started(url: String) {
        committed = url
        loading = true
        settle(url)
    }

    /** `onPageFinished` */
    fun finished(url: String) {
        committed = url
        loading = false
        settle(url)
    }

    /** `doUpdateVisitedHistory`: a single-page app moved without a request */
    fun historyChanged(url: String) {
        committed = url
    }

    /** `onReceivedError` for the main frame */
    fun failed(url: String) {
        settle(url)
    }

    /** An HTTP auth challenge is waiting for its answer. */
    fun challengeOpened() {
        challenges++
    }

    fun challengeAnswered() {
        if (challenges > 0) challenges--
    }

    /**
     * The main frame's URL: the committed one, except while a challenge is open, when it is the one
     * being loaded.
     */
    val currentUrl: String?
        get() = if (challenges > 0) pending ?: committed else committed

    /** False from `onPageStarted` until `onPageFinished`. */
    val isLoaded: Boolean get() = !loading

    /**
     * Drops the pending URL once [url] of the same origin arrived. A late event of the page before
     * (another scheme or port) must not make a newer request look finished: the credential would be
     * pinned for one origin and sent to another.
     */
    private fun settle(url: String) {
        val waiting = pending ?: return
        if (originKey(waiting) == originKey(url)) pending = null
    }

    private fun originKey(url: String): String = try {
        val uri = URI(url.substringBefore('?').substringBefore('#'))
        val scheme = uri.scheme?.lowercase()
        val port = if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80
        "$scheme://${uri.host?.lowercase() ?: uri.rawAuthority?.lowercase()}:$port"
    } catch (_: Exception) {
        url
    }
}
