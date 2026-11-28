package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.session.displayAddress
import io.github.engmohamedhosny.routerpage.session.startUrl
import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.signin.RouterAddress
import io.github.engmohamedhosny.routerpage.signin.SavedRouter
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.signin.SignInOutcome
import io.github.engmohamedhosny.routerpage.signin.SignInReason
import io.github.engmohamedhosny.routerpage.ui.components.PageSecurity
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingStep
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.ui.screens.loading.StepStatus
import io.github.engmohamedhosny.routerpage.ui.screens.start.AddressChip
import io.github.engmohamedhosny.routerpage.web.SignInText
import kotlin.math.roundToInt

/* Pure rules between the engine (proxy, sign-in, discovery) and the stateless screens. */

object Addresses {
    /** The addresses most ISP routers here use, offered under the start page's field. */
    val COMMON = listOf("192.168.1.1", "192.168.0.1", "192.168.1.254", "10.0.0.138", "192.168.100.1")

    const val MAX_CHIPS = 5
    private const val MAX_RECENT_CHIPS = 2
    const val MAX_RECENTS = 8

    /** What the user typed, as a URL to load: http unless they say otherwise. Null: not an address. */
    fun toUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val url = if ("://" in text) text else "http://$text"
        // also refuses any scheme but http(s), and user@host
        return if (RouterAddress.parse(url) == null) null else url
    }

    /** A saved router's first request: once bound to https it goes straight there. */
    fun savedUrl(router: SavedRouter): String = router.startUrl()

    /** `host` or `host:port`, as the address pill and the lists show it. */
    fun display(url: String): String = displayAddress(url)

    fun recorded(recents: List<String>, address: String): List<String> =
        (listOf(address) + recents.filterNot { it == address }).take(MAX_RECENTS)

    /**
     * What the start page offers under its field: only addresses opened before and routers found on
     * this network, each once, at most 5. The last 2 opened come first, then what discovery found,
     * then older ones while there is room.
     */
    fun chips(recents: List<String>, found: List<String>): List<AddressChip> {
        val opened = recents.distinct()
        val first = opened.take(MAX_RECENT_CHIPS)
        return (first + found + opened)
            .distinct()
            .take(MAX_CHIPS)
            .map { AddressChip(it, openedBefore = it in opened) }
    }

    /** [url], a plain-http one, on https and its usual port; null for anything else. */
    fun httpsUrl(url: String): String? {
        val origin = Origin.of(url) ?: return null
        if (origin.https) return null
        val rest = url.substringAfter("://")
        val path = rest.indexOfAny(charArrayOf('/', '?', '#', '\\')).let { if (it < 0) "" else rest.substring(it) }
        return Origin("https", origin.host, Origin.defaultPort("https")).toString() + path
    }

    /**
     * What the address bar holds when it is tapped on [url]: the short form for plain http, the
     * whole URL otherwise, so that Go on it asks for the same page.
     */
    fun editText(url: String): String {
        if (!url.startsWith("http://", ignoreCase = true)) return url
        val rest = url.substring("http://".length)
        return if (rest.indexOf('/') == rest.length - 1) rest.dropLast(1) else rest
    }
}

/** The address bar while it is typed in. [initial] is what it held when it was tapped. */
data class AddressEdit(val initial: String, val text: String = initial)

/** What "Go" in the address bar does. */
sealed interface AddressGo {
    /** nothing typed: just stop editing */
    data object Close : AddressGo

    /** the address was not changed: load the page again */
    data object Reload : AddressGo

    /** open what was typed, as the start page's field would */
    data class Open(val input: String) : AddressGo

    /** not a router address: say so and keep editing */
    data object Invalid : AddressGo
}

fun addressGo(edit: AddressEdit): AddressGo {
    val text = edit.text.trim()
    return when {
        text.isEmpty() -> AddressGo.Close
        text == edit.initial -> AddressGo.Reload
        Addresses.toUrl(text) == null -> AddressGo.Invalid
        else -> AddressGo.Open(text)
    }
}

/** `"TLS 1.0"` as the engine names it to `"1.0"` as the screens print it. */
fun shortTlsVersion(name: String?): String? =
    name?.removePrefix("TLSv")?.removePrefix("TLS")?.trim()?.takeIf { it.matches(Regex("""\d\.\d""")) }

/** Old enough for the "Opened with legacy TLS" note. */
fun isLegacyTls(version: String?): Boolean = version == "1.0" || version == "1.1"

/** Shown while the version of an https router is not known (yet). */
const val UNKNOWN_TLS = "1.x"

fun securityFor(url: String, tlsVersion: String?): PageSecurity =
    if (url.startsWith("https://", ignoreCase = true)) {
        PageSecurity.Tls(tlsVersion ?: UNKNOWN_TLS)
    } else {
        PageSecurity.Http
    }

/** Where the automatic sign-in of one open stands. */
enum class SignInPhase {
    /** no saved sign-in for this open */
    None,

    /** looking for a login form */
    Waiting,

    /** a question is on screen */
    Asking,

    /** the credential is on its way, being verified */
    InProgress,

    Done,
}

/**
 * Whether the page may be shown yet. A saved router's page stays covered while it loads and signs
 * in underneath, so the login form is never seen being filled: only a final outcome reveals it.
 *
 * @param searchOver the engine stopped looking at the page without saying anything: no form to fill
 * @param timedOut the safety timeout: show the page anyway
 */
fun mayReveal(phase: SignInPhase, pageFinished: Boolean, searchOver: Boolean = false, timedOut: Boolean = false): Boolean =
    when (phase) {
        // the question covers the page itself; the timeout starts again once it is answered
        SignInPhase.Asking -> false
        SignInPhase.None, SignInPhase.Done -> pageFinished || timedOut
        SignInPhase.Waiting -> timedOut || (pageFinished && searchOver)
        SignInPhase.InProgress -> timedOut
    }

/** What the "router wakes up" screen knows about one open. */
data class LoadingFacts(
    val address: String,
    val https: Boolean = false,
    val tlsVersion: String? = null,
    /** the saved user of an open that will sign in; null = no sign-in step */
    val signInUser: String? = null,
    val pageStarted: Boolean = false,
    val pageFinished: Boolean = false,
    val signInPhase: SignInPhase = SignInPhase.None,
)

/**
 * The checklist: only the steps this open really has (no security step over plain HTTP, no sign-in
 * step without a saved user), the first unfinished one current.
 */
fun loadingSteps(f: LoadingFacts): List<LoadingStep> {
    val steps = ArrayList<Pair<Boolean, (StepStatus) -> LoadingStep>>()
    steps += f.pageStarted to { s -> LoadingStep.Find(f.address, s) }
    if (f.https) {
        steps += (f.pageStarted && (f.tlsVersion != null || f.pageFinished)) to
            { s -> LoadingStep.Security(f.tlsVersion ?: UNKNOWN_TLS, s) }
    }
    if (f.signInUser != null) {
        steps += (f.signInPhase == SignInPhase.Done) to { s -> LoadingStep.SignIn(f.signInUser, s) }
    }
    steps += false to { s -> LoadingStep.Page(s) }

    var currentGiven = false
    return steps.map { (done, make) ->
        make(
            when {
                // a later step cannot read as done while an earlier one still runs
                done && !currentGiven -> StepStatus.Done
                !currentGiven -> StepStatus.Current.also { currentGiven = true }
                else -> StepStatus.Pending
            },
        )
    }
}

/** The toast of one sign-in event, or null for the silent ones. */
fun toastFor(event: SignInEvent): RouterToast? = when (event) {
    is SignInEvent.SignedInAutomatically ->
        if (event.user.isEmpty()) message(event, warn = false) else RouterToast.SignedIn(event.user)

    SignInEvent.NotSupported -> RouterToast.AutoSignInNotSupported
    SignInEvent.Captcha, SignInEvent.Busy, SignInEvent.PasswordNeeded -> message(event, warn = true)
    is SignInEvent.Finished -> when (val outcome = event.outcome) {
        is SignInOutcome.Failed ->
            if (outcome.reason in WRONG_PASSWORD_REASONS) RouterToast.WrongPassword else message(event, warn = true)

        is SignInOutcome.Uncertain -> message(event, warn = true)
        is SignInOutcome.Skipped ->
            if (outcome.reason in QUIET_SKIPS) null else RouterToast.Message(NOT_SIGNED_IN, warn = true)

        else -> null
    }
    // the prompt says it, and the loading checklist shows it
    is SignInEvent.AskConfirmation, is SignInEvent.SigningIn -> null
}

private val WRONG_PASSWORD_REASONS =
    setOf(SignInReason.WRONG_PASSWORD, SignInReason.REJECTED, SignInReason.STILL_ON_LOGIN)

/** Skips that need no toast of their own: nothing to sign in with, closed, or already said. */
private val QUIET_SKIPS = setOf(
    SignInReason.CANCELLED,
    SignInReason.NO_SAVED_SIGN_IN,
    SignInReason.BUSY,
    SignInReason.PASSWORD_UNREADABLE,
)

private const val NOT_SIGNED_IN = "Not signed in — sign in manually"

private fun message(event: SignInEvent, warn: Boolean): RouterToast? =
    SignInText.message(event)?.let { RouterToast.Message(it, warn) }

/**
 * The top bar hides while the page scrolls down and returns on the way up. Hiding it resizes the
 * WebView, which scrolls on its own: changes right after a switch are ignored.
 */
class ScrollBarPolicy(
    private val thresholdPx: Int,
    private val settleMillis: Long = 350,
) {
    var visible = true
        private set

    private var travelled = 0
    private var switchedAt = Long.MIN_VALUE / 2

    fun onScroll(y: Int, oldY: Int, nowMillis: Long): Boolean {
        if (nowMillis - switchedAt < settleMillis) return visible
        val delta = y - oldY
        // a change of direction starts the count again
        travelled = if ((delta >= 0) == (travelled >= 0)) travelled + delta else delta
        if (y <= 0) {
            switch(true, nowMillis)
        } else if (visible && travelled > thresholdPx && y > thresholdPx * 2) {
            switch(false, nowMillis)
        } else if (!visible && travelled < -thresholdPx) {
            switch(true, nowMillis)
        }
        return visible
    }

    fun reset() {
        visible = true
        travelled = 0
        switchedAt = Long.MIN_VALUE / 2
    }

    private fun switch(to: Boolean, now: Long) {
        if (visible == to) return
        visible = to
        travelled = 0
        switchedAt = now
    }
}

/** The ⋮ menu's zoom stepper: what [android.webkit.WebView.zoomBy] is asked to do. */
object Zoom {
    const val MIN = 50
    const val MAX = 300
    private const val STEP = 25

    /**
     * The next percentage and the factor to apply to the page; factor 1 at either end, and when a
     * pinch already went past it.
     */
    fun step(percent: Int, up: Boolean): Pair<Int, Float> {
        val next = if (up) {
            maxOf(percent, minOf(percent + STEP, MAX))
        } else {
            minOf(percent, maxOf(percent - STEP, MIN))
        }
        return next to next.toFloat() / percent
    }
}

/**
 * The zoom percentage, relative to how the page was laid out, from the page's reported scale
 * changes. Layout changes the scale too, so only changes after the user touched the page (or used
 * the stepper) count, and a change that comes with a new width (rotation) is not a zoom.
 */
class ZoomTracker {
    private var exact = 100f
    private var armed = false
    private var width = 0

    val percent: Int get() = exact.roundToInt()

    /** A new page: back to 100 until the user acts on it. */
    fun reset() {
        exact = 100f
        armed = false
    }

    fun userActed(viewWidth: Int) {
        armed = true
        width = viewWidth
    }

    fun onScale(oldScale: Float, newScale: Float, viewWidth: Int): Int {
        val resized = viewWidth != width
        width = viewWidth
        if (armed && !resized && oldScale > 0f && newScale > 0f) exact *= newScale / oldScale
        return percent
    }
}
