package io.github.engmohamedhosny.routerpage.signin

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred

/*
 * Everything the sign-in engine needs from the app, and everything it tells it. The engine runs on
 * one thread (the main thread in the app): call it there, and implement these for that thread.
 */

/** The router WebView's main frame. */
interface PageDriver {
    /**
     * The origin of the main frame's current document (`scheme://host[:port]`; a full URL is fine
     * too), or null before there is one. While an HTTP auth challenge is pending for a main-frame
     * load, this must be the origin being loaded.
     */
    fun currentOrigin(): String?

    /** False from a main-frame `onPageStarted` until its `onPageFinished`. */
    fun isMainFrameLoaded(): Boolean

    /**
     * `evaluateJavascript` in the main frame: the raw JSON result, or null when it could not run.
     * Must be cancellable (`suspendCancellableCoroutine`). No script given to it holds a credential.
     */
    suspend fun evaluate(script: String): String?

    /**
     * A new private port to the credential helper of the main frame, delivered only to exactly
     * [origin] ([CredentialChannel.open]); null when that is not possible.
     */
    fun openCredentialPort(origin: String): CredentialPort?
}

/** The app's end of the private MessagePort. */
interface CredentialPort {
    /** The next message from the helper, or null once the port is gone. */
    suspend fun receive(): String?

    fun send(message: String)

    fun close()
}

/** Main-frame lifecycle of the router WebView. Subframe errors must NOT be forwarded. */
sealed interface PageEvent {
    val url: String

    /** `onPageStarted` */
    data class Started(override val url: String) : PageEvent

    /** `onPageFinished` */
    data class Finished(override val url: String) : PageEvent

    /** `doUpdateVisitedHistory`: how a single-page app moves */
    data class HistoryChanged(override val url: String) : PageEvent

    /** `onReceivedHttpError` with `request.isForMainFrame` */
    data class HttpError(override val url: String, val status: Int) : PageEvent

    /** `onReceivedError` with `request.isForMainFrame` */
    data class LoadError(override val url: String) : PageEvent
}

/** The proxy's in-flight certificate pin (`proxy.signInPin`). */
interface PinControl {
    fun arm(ip: String, port: Int, certSha256: ByteArray)

    fun disarm(ip: String, port: Int)
}

/** The certificate of the router's upstream connection, as the proxy last saw it. */
class UpstreamCert(val ip: String, val sha256: ByteArray)

fun interface CertSource {
    fun lookup(host: String, port: Int): UpstreamCert?
}

/** Feed it from `ProxyListener.onUpstreamTls` (any thread). */
class UpstreamCertStore : CertSource {
    private val certs = ConcurrentHashMap<Pair<String, Int>, UpstreamCert>()

    /** @param ip the dialled address literal (`info.address.hostAddress`) */
    fun record(host: String, ip: String, port: Int, certSha256: ByteArray?) {
        val key = Origin.normalizeHostName(host) to port
        if (certSha256 == null) certs.remove(key) else certs[key] = UpstreamCert(ip, certSha256.copyOf())
    }

    override fun lookup(host: String, port: Int): UpstreamCert? = certs[Origin.normalizeHostName(host) to port]

    fun clear() = certs.clear()
}

/** The access point the phone is on. Reading it (and its permission) is the UI's job. */
fun interface BssidSource {
    suspend fun currentBssid(): String?
}

/** Why a sign-in did not succeed. [text] is the log wording. */
enum class SignInReason(val text: String) {
    WRONG_PASSWORD("wrong password: the router asked again (401)"),
    STILL_ON_LOGIN("the router stayed on the sign-in page"),
    REJECTED("the router did not accept the sign-in"),
    HTTP_ERROR("HTTP error after signing in"),
    LOAD_ERROR("the page failed to load after signing in"),
    LEFT_ORIGIN("the page left the router after signing in"),
    NO_ANSWER("no answer after signing in"),
    NO_VERDICT("the page showed neither success nor failure"),
    NO_SAVED_SIGN_IN("no saved sign-in"),
    NO_USERNAME("no username saved for this router"),
    PASSWORD_UNREADABLE("the saved password cannot be read"),
    CERTIFICATE_UNKNOWN("certificate unknown"),
    ADDRESS_CHANGED("address changed"),
    CERTIFICATE_CHANGED_AGAIN("certificate changed again"),
    ROUTER_CHANGED("the router changed while asking"),
    PAGE_UNREADABLE("page changed (not readable)"),
    PAGE_ORIGIN("page changed (origin)"),
    PAGE_DOM("page changed (dom)"),
    PAGE_DISABLED("page changed (disabled)"),
    CHANNEL_UNAVAILABLE("this WebView cannot sign in automatically"),
    NO_READY("the page did not take the credential channel"),
    BUSY("the router has another session open"),
    CANCELLED("cancelled"),
    INTERNAL("internal error"),
}

sealed class SignInOutcome(private val word: String, val reason: SignInReason?) {
    data object Success : SignInOutcome("success", null)

    /** sent, and the router refused it: the next open asks first */
    class Failed(reason: SignInReason) : SignInOutcome("failed", reason)

    /** sent, and success could not be told: the next open asks first */
    class Uncertain(reason: SignInReason) : SignInOutcome("uncertain", reason)

    /** nothing was judged */
    class Skipped(reason: SignInReason) : SignInOutcome("skipped", reason)

    /** the user said no */
    data object Declined : SignInOutcome("declined", null)

    /** as in the desktop log line: `success`, `failed (…)`, … */
    final override fun toString(): String = if (reason == null) word else "$word (${reason.text})"

    final override fun equals(other: Any?): Boolean =
        other is SignInOutcome && other.word == word && other.reason == reason

    final override fun hashCode(): Int = 31 * word.hashCode() + (reason?.hashCode() ?: 0)
}

data class ConfirmRequest(
    val routerId: String,
    val name: String,
    val host: String,
    val user: String,
    val reason: ConfirmReason,
    /** [ConfirmReason.GENERIC_FORM_CHANGED] only: the path of the page that holds the form */
    val path: String? = null,
    /** the password would travel over plain http */
    val unencrypted: Boolean = false,
)

sealed interface SignInEvent {
    /** Show the question and call [answer] once. The sign-in waits for it. */
    class AskConfirmation(val request: ConfirmRequest, private val reply: CompletableDeferred<ConfirmAnswer>) : SignInEvent {
        fun answer(answer: ConfirmAnswer) {
            reply.complete(answer)
        }
    }

    /** the credential is about to be handed over ("Signing in as …") */
    data class SigningIn(val user: String) : SignInEvent

    /** verified success */
    data class SignedInAutomatically(val user: String) : SignInEvent

    /** a password box no model knows; at most once per open */
    data object NotSupported : SignInEvent

    /** the login form also asks for a code; nothing was sent */
    data object Captcha : SignInEvent

    /** another admin session is open: not a wrong password */
    data object Busy : SignInEvent

    /** the vault lost the password: ask the user to type it again */
    data object PasswordNeeded : SignInEvent

    /** the final result of the one attempt ([SignInOutcome.Declined] included, which is silent) */
    data class Finished(val outcome: SignInOutcome) : SignInEvent
}

/** How a look for a login form ended when there is nothing to sign in to and no event says so. */
enum class SearchEnd {
    /** a model recognised its app already signed in */
    SIGNED_IN,

    /** no login form, and no password box that would be reported as unsupported */
    NO_FORM,

    /** this finished page is not one to search: an error status, or another host */
    NOT_SEARCHED,
}

/** The answer to an HTTP auth challenge. */
sealed interface AuthReply {
    /** `handler.proceed(user, String(password))` at once: [password] is zeroed when the callback returns. */
    class Supply(val user: String, val password: CharArray) : AuthReply

    /** do not answer for the user: cancel, or show the sign-in dialog */
    data object Manual : AuthReply
}

data class SignInTimings(
    val probeIntervalMs: Long = 150,
    /** how long one page may take to show a known login form */
    val detectWindowMs: Long = 2500,
    /** the overall limit for an app that is recognised but still starting */
    val detectMaxMs: Long = 20_000,
    val evaluateTimeoutMs: Long = 2000,
    /** how far apart the two generic looks that must agree are */
    val genericGapMs: Long = 300,
    val readyTimeoutMs: Long = 1000,
    /** how long a verdict is still awaited once the page started to navigate */
    val verdictGraceMs: Long = 500,
    /** quiet time before a post-login page is judged */
    val settleMs: Long = 1500,
    /** generic: how long the password box may stay, with no reload, before the sign-in failed */
    val stillThereMs: Long = 8000,
    /** the HTTP auth path's verification limit */
    val authVerifyMs: Long = 10_000,
)
