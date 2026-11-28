package io.github.engmohamedhosny.routerpage.web

import android.webkit.HttpAuthHandler
import android.webkit.WebView
import io.github.engmohamedhosny.routerpage.signin.AuthReply
import io.github.engmohamedhosny.routerpage.signin.CredentialChannel
import io.github.engmohamedhosny.routerpage.signin.CredentialPort
import io.github.engmohamedhosny.routerpage.signin.PageDriver
import io.github.engmohamedhosny.routerpage.signin.PageEvent
import io.github.engmohamedhosny.routerpage.signin.RouterAddress
import io.github.engmohamedhosny.routerpage.signin.SignInDeps
import io.github.engmohamedhosny.routerpage.signin.SignInOrchestrator
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Auto sign-in for ONE open of one saved router: the credential helper of its WebView, the
 * orchestrator, and the [PageDriver] between them. Create it before the first load of a fresh
 * WebView, and [close] it before that router is closed or another one opened. Main thread only.
 *
 * @param deps builds the orchestrator's dependencies around this open's page driver
 */
class RouterSignIn(
    val routerId: String,
    private val webView: WebView,
    private val tracker: MainFrameTracker,
    address: RouterAddress,
    submitFunctions: Map<String, String>,
    scope: CoroutineScope,
    deps: (PageDriver) -> SignInDeps,
) {
    private var closed = false

    private val channel = CredentialChannel(webView, submitFunctions)

    /** False: no form sign-in on this WebView; the HTTP auth path still works. */
    val channelInstalled: Boolean = channel.install(address.helperOrigins())

    private val driver = object : PageDriver {
        override fun currentOrigin(): String? = tracker.currentUrl

        override fun isMainFrameLoaded(): Boolean = tracker.isLoaded

        override suspend fun evaluate(script: String): String? {
            if (closed) return null
            return suspendCancellableCoroutine { continuation ->
                webView.evaluateJavascript(script) { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
            }
        }

        override fun openCredentialPort(origin: String): CredentialPort? = if (closed) null else channel.open(origin)
    }

    private val orchestrator = SignInOrchestrator(routerId, deps(driver), scope)

    /** Main-frame events of this WebView only. */
    fun onPageEvent(event: PageEvent) {
        if (!closed) orchestrator.onPageEvent(event)
    }

    /**
     * A challenge that is not the proxy's. [handler] is either answered here with the saved
     * sign-in, or [manual] is called (now or later) and has to answer it.
     *
     * @param answering runs just before the saved sign-in is given to [handler]
     */
    fun onHttpAuth(
        handler: HttpAuthHandler,
        host: String,
        realm: String,
        answering: () -> Unit = {},
        manual: () -> Unit,
    ) {
        if (closed) return handler.cancel()
        tracker.challengeOpened()
        orchestrator.onHttpAuth(host, realm) { reply ->
            tracker.challengeAnswered()
            when {
                // the router is being closed: the WebView goes away with the challenge
                closed -> handler.cancel()
                // the char array is zeroed when this returns; proceed() needs a String
                reply is AuthReply.Supply -> {
                    answering()
                    handler.proceed(reply.user, String(reply.password))
                }
                else -> manual()
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        orchestrator.cancel()
        channel.remove()
    }
}
