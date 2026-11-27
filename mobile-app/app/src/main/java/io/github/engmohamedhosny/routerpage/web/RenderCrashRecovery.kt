package io.github.engmohamedhosny.routerpage.web

/**
 * Tracks the last loaded URL and caps automatic reload-after-renderer-crash to once per URL so a
 * crashing page cannot trap the WebView in an infinite reload loop (API 26+ `onRenderProcessGone`).
 */
class RenderCrashRecovery {

    sealed interface Action {
        data class ReloadOnce(val url: String) : Action
        data object Exhausted : Action
        data object NoUrl : Action
    }

    private var lastUrl: String? = null
    private var reloadedForUrl: String? = null

    /** Call when the user or app explicitly requests loading [url]. */
    fun onLoadRequested(url: String) {
        if (url.isBlank()) return
        lastUrl = url
        reloadedForUrl = null
    }

    /** Call from `onPageStarted` so redirects and in-page navigations update the recovery URL. */
    fun onNavigationStarted(url: String) {
        if (url.isBlank() || url == "about:blank") return
        if (url != lastUrl) {
            lastUrl = url
            if (url != reloadedForUrl) {
                reloadedForUrl = null
            }
        }
    }

    /** Call from `onPageFinished` once a load completes cleanly, re-arming one-shot recovery. */
    fun onPageFinished(url: String) {
        if (url.isNotBlank() && url != "about:blank") {
            lastUrl = url
        }
        reloadedForUrl = null
    }

    /** Decide what to do after the main WebView's render process dies. */
    fun onRenderProcessGone(): Action {
        val url = lastUrl ?: return Action.NoUrl
        if (reloadedForUrl == url) return Action.Exhausted
        reloadedForUrl = url
        return Action.ReloadOnce(url)
    }
}
