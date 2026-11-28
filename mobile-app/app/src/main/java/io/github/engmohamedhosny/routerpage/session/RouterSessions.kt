package io.github.engmohamedhosny.routerpage.session

import android.app.Activity
import io.github.engmohamedhosny.routerpage.App
import io.github.engmohamedhosny.routerpage.signin.PinControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The router sessions of one Activity and what they share: the startup wipe, the wipes between
 * routers, the certificate pin and the one-sign-in-per-router rule. Main thread only.
 */
class RouterSessions(
    val activity: Activity,
    val app: App,
    val scope: CoroutineScope,
) {
    private val httpAuth = app.transport.httpAuth

    /** The in-flight certificate pin, shared by all sessions. */
    val pin: PinControl = SharedPin(app.transport.signInPin)

    private val sessions = ArrayList<RouterSession>()
    private val wipeLock = Mutex()
    private var startup: Deferred<Boolean>? = null

    /**
     * Before anything loads: the previous run's session is gone, and the WebView is routed through
     * the proxy (plan §3.1, §5).
     */
    fun start(onReady: (Boolean) -> Unit = {}) {
        startup = scope.async {
            wipeLock.withLock { Wipes.everything(activity, null, httpAuth) }
            val proxied = app.transport.ready.await()
            onReady(proxied)
            proxied
        }
    }

    /** The startup wipe is done and the WebView goes through the proxy. False: WebView too old. */
    suspend fun ready(): Boolean = startup?.await() ?: false

    fun create(host: RouterSessionHost): RouterSession = RouterSession(this, host).also { sessions.add(it) }

    /** [session] is gone for good (its tab was closed). It must already be closed. */
    fun forget(session: RouterSession) {
        sessions.remove(session)
    }

    /** Closes every session, without wiping: the next start wipes. No HTTP auth stays armed. */
    fun closeAll() {
        sessions.forEach { it.close() }
        httpAuth.disarmAll()
    }

    /** Wipes everything now ("Clear browsing data"). Close the sessions first. */
    suspend fun wipeEverything() {
        wipeLock.withLock { Wipes.everything(activity, null, httpAuth) }
    }

    private fun targetsBut(session: RouterSession): List<RouterTarget> =
        sessions.filter { it !== session }.mapNotNull { it.target }

    /** Wipes what must not reach [next], without logging the other sessions out. */
    internal suspend fun wipeBeforeOpen(session: RouterSession, view: android.webkit.WebView, next: RouterTarget) {
        wipeLock.withLock {
            when (wipeBeforeOpening(next, targetsBut(session))) {
                WipeScope.Everything -> Wipes.everything(activity, view, httpAuth)
                WipeScope.Host -> Wipes.host(hostOf(next.url), httpAuth)
                WipeScope.Nothing -> {}
            }
        }
    }

    internal fun wipeAfterLeave(session: RouterSession, left: RouterTarget, done: () -> Unit) {
        scope.launch {
            wipeLock.withLock {
                // decided under the lock: another router may have been opened meanwhile
                when (wipeAfterLeaving(left, targetsBut(session))) {
                    WipeScope.Everything -> Wipes.everything(activity, null, httpAuth)
                    WipeScope.Host -> Wipes.host(hostOf(left.url), httpAuth)
                    WipeScope.Nothing -> {}
                }
            }
            done()
        }
    }

    internal fun sharesAuth(session: RouterSession, left: RouterTarget): Boolean =
        sharesAuth(left, targetsBut(session))

    /** Another session may still send the saved sign-in of [routerId]. */
    internal fun signingInElsewhere(session: RouterSession, routerId: String): Boolean =
        sessions.any { it !== session && it.mayStillSignIn(routerId) }
}
