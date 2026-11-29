package io.github.engmohamedhosny.routerpage.session

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import io.github.engmohamedhosny.routerpage.signin.PageEvent
import io.github.engmohamedhosny.routerpage.signin.SearchEnd
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.web.RenderCrashRecovery
import io.github.engmohamedhosny.routerpage.web.RouterError

/** What became of the automatic sign-in when an open started. */
sealed interface SignInStart {
    /** a typed address, or a saved router that is gone */
    data object NoSavedRouter : SignInStart

    /** the engine watches this open; it only signs in when there is a saved password */
    data class Armed(val hasPassword: Boolean) : SignInStart

    /** another session is signing in to this router right now: this one sends nothing */
    data object BusyElsewhere : SignInStart
}

/**
 * The screen around one [RouterSession]. Everything that decides what may be sent, shown or kept is
 * the session's; the host only presents it. All calls are on the main thread, and all of them are
 * about the session's own current WebViews.
 */
interface RouterSessionHost {

    /** A new router WebView, before its first load: view listeners (find, scroll, downloads). */
    fun onWebViewCreated(view: WebView, isChild: Boolean) {}

    /** Main frame only, like the other page callbacks. */
    fun onPageStarted(url: String) {}

    fun onPageFinished(view: WebView, url: String) {}

    fun onPageEvent(view: WebView, event: PageEvent) {}

    /** [RouterSession.pageError] was set by a failed load. */
    fun onPageError(error: RouterError) {}

    /** One-time automatic fallback from a broken plain-HTTP response to [httpsUrl]. */
    fun onHttpsFallback(httpsUrl: String) {}

    fun onStatus(status: String) {}

    fun onProgress(percent: Int) {}

    fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {}

    /** A file input of the page. False: nothing will answer [callback]. */
    fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean = false

    fun onPopupOpened() {}

    /** A public http(s) link: ask before [ExternalLinks.open]. */
    fun onExternalLink(uri: Uri)

    /** The WebView cannot be routed through the proxy, so nothing was loaded. */
    fun onUnsupportedWebView() {}

    fun onSignInStarted(start: SignInStart) {}

    /** [RouterSession.question] is already updated. */
    fun onSignInEvent(event: SignInEvent) {}

    fun onSearchEnded(end: SearchEnd) {}

    /** [RouterSession.authChallenge] waits for [RouterSession.submitAuth] or [RouterSession.cancelAuth]. */
    fun onManualAuth() {}

    /** "Remember for this router" after the router accepted the password. */
    fun onRemembered(stored: Boolean) {}

    /** The sign-in, question, challenge and popups of the open are being dropped. */
    fun onSessionEnded() {}

    /** The main WebView was replaced after its renderer died; [action] says what is being done. */
    fun onRendererGone(action: RenderCrashRecovery.Action) {}

    /** Whether an armed sign-in may still send (only one session at a time may, per router). */
    fun signInMayStillSend(): Boolean = true

    fun askBeforeSavedSignIn(): Boolean = false
}
