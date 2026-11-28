package io.github.engmohamedhosny.routerpage.signin

import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

class SignInDeps(
    val routers: RouterRepository,
    val vault: Vault,
    val models: ModelRegistry,
    val page: PageDriver,
    val certs: CertSource,
    val pin: PinControl,
    val events: (SignInEvent) -> Unit,
    /** a monotonic clock in ms: `SystemClock::elapsedRealtime` */
    val clock: () -> Long,
    val bssid: BssidSource = BssidSource { null },
    val askBeforeSavedSignIn: () -> Boolean = { false },
    val log: (String) -> Unit = {},
    val timings: SignInTimings = SignInTimings(),
    /** The look for a login form ended with nothing to do and no [SignInEvent]. */
    val searchEnded: (SearchEnd) -> Unit = {},
)

/**
 * Auto sign-in for ONE open of one saved router (a new open = a new instance): the desktop's
 * `signin/session.ts`.
 *
 *  - at most one attempt per instance: a form submit or one HTTP auth answer, never a retry, never
 *    on reload (the HG531 locks the account after about three bad attempts);
 *  - [SignInPolicy] decides whether to go, ask or skip;
 *  - success is reported only after it was VERIFIED;
 *  - a login form is looked for by bounded polling (single-page apps render it after load);
 *  - a page with a password box that no model knows is reported once;
 *  - the generic model runs last, must see the same form twice, and may end 'uncertain';
 *  - the upstream certificate pin is armed from authorisation to the outcome, on every exit path.
 *
 * Single-threaded: call every method on the thread of [parent]'s dispatcher (main).
 */
class SignInOrchestrator(
    val routerId: String,
    private val deps: SignInDeps,
    parent: CoroutineScope,
) {
    private val job = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)
    private val done = CompletableDeferred<SignInOutcome>()
    private val timings = deps.timings

    /** the one attempt of this open has been claimed */
    private var used = false

    /** the page was already searched for a login form (once per open) */
    private var searched = false
    private var cancelled = false

    /** the credential has left the app */
    private var sent = false
    private var authSupplied = false
    private var signedInUser = ""
    private var result: SignInOutcome? = null
    private var unpin: (() -> Unit)? = null
    private var port: CredentialPort? = null
    private var watch: NavigationWatch? = null
    private var failedUrl: String? = null
    private var pendingReply: ((AuthReply) -> Unit)? = null

    init {
        // the scope may be cancelled from outside: the pin must not stay armed
        job.invokeOnCompletion { releasePin() }
    }

    /** Resolves when the attempt, if one is ever made, has its outcome (or on [cancel]). */
    val outcome: Deferred<SignInOutcome> get() = done

    val attempted: Boolean get() = used

    /** The router was closed or switched: no further attempt, pins released. */
    fun cancel() {
        if (cancelled) return
        cancelled = true
        used = true
        searched = true
        // sent but never judged: the next open asks first
        if (sent && result == null) deps.routers.learn(routerId) { it.copy(lastSignInFailed = true) }
        finish(SignInOutcome.Skipped(SignInReason.CANCELLED))
        replyAuth(AuthReply.Manual)
        job.cancel()
    }

    /** Every main-frame event of the router WebView, from the first load on. */
    fun onPageEvent(event: PageEvent) {
        if (cancelled) return
        watch?.accept(event)
        when (event) {
            is PageEvent.HttpError -> if (event.status >= 400) failedUrl = event.url
            is PageEvent.LoadError -> failedUrl = event.url
            // an error page finishes too: it must not use up the one search of this open
            is PageEvent.Finished -> if (event.url == failedUrl) {
                failedUrl = null
                if (!searched) searchOver(SearchEnd.NOT_SEARCHED)
            } else {
                startSearch(event.url)
            }
            else -> {}
        }
    }

    /**
     * `onReceivedHttpAuthRequest` for anything that is not the proxy. [reply] is called exactly
     * once, now or later (the confirmation may take a while), on the same thread.
     */
    fun onHttpAuth(host: String, realm: String, reply: (AuthReply) -> Unit) {
        val router = deps.routers.get(routerId)
        val address = router?.parsedAddress
        if (cancelled || address == null || !router.hasPassword || !address.isHost(host)) return reply(AuthReply.Manual)
        if (used) {
            // asked again after we answered: the password was wrong. Never answer twice.
            if (authSupplied) fail(SignInReason.WRONG_PASSWORD)
            return reply(AuthReply.Manual)
        }
        used = true
        pendingReply = reply
        scope.launch {
            try {
                guarded { runAuth(address, realm) }
            } finally {
                replyAuth(AuthReply.Manual)
            }
        }
    }

    private fun replyAuth(answer: AuthReply) {
        val reply = pendingReply ?: return
        pendingReply = null
        reply(answer)
    }

    private fun startSearch(url: String) {
        if (used || searched) return
        val router = deps.routers.get(routerId) ?: return
        val address = router.parsedAddress ?: return
        val host = Origin.of(url)?.host
        if (!router.hasPassword || host != address.host) {
            if (router.hasPassword && host != null) searchOver(SearchEnd.NOT_SEARCHED)
            return
        }
        searched = true
        scope.launch { guarded { runForm(address) } }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            cancel()
            throw e
        } catch (e: Exception) {
            // only the class: a message could repeat what was being sent
            deps.log("sign-in $routerId: internal error (${e.javaClass.simpleName})")
            if (used) {
                if (sent) unsure(generic = false) else finish(SignInOutcome.Skipped(SignInReason.INTERNAL))
            } else {
                searchOver(SearchEnd.NO_FORM)
            }
        }
    }

    // ------------------------------------------------------------------ finding the form

    private class Found(val model: SignInModel, val origin: Origin, val generic: FormProbe.Found?)

    private fun routerOrigin(address: RouterAddress): Origin? =
        Origin.of(deps.page.currentOrigin())?.takeIf { it.host == address.host }

    private suspend fun evaluate(script: String): Any? {
        val raw = try {
            withTimeoutOrNull(timings.evaluateTimeoutMs) { deps.page.evaluate(script) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return Json.parseOrNull(raw)
    }

    /**
     * Probes about every 150 ms until a model matches, for about 2.5 s. Once a model has recognised
     * its app still starting it gets up to 20 s, across a move to another origin (http → https) too;
     * such a move also starts the short window again. No probe carries a credential.
     */
    private suspend fun findForm(address: RouterAddress): Found? {
        val started = deps.clock()
        var since = started
        var origin: Origin? = null
        var models = emptyList<SignInModel>()
        var starting = false
        var candidate: String? = null
        var candidateAt = 0L
        var probed = false
        while (!used) {
            val current = routerOrigin(address) ?: return searchOver(SearchEnd.NO_FORM)
            if (current != origin) {
                origin = current
                models = deps.models.forOrigin(current.toString())
                since = deps.clock()
                candidate = null
                probed = false
            }
            var waiting = false
            var timedOut = false
            for (model in models) {
                if (model.generic) {
                    if (waiting || timedOut) {
                        candidate = null
                        continue
                    }
                    if (candidate != null && deps.clock() - candidateAt < timings.genericGapMs) continue
                }
                val value = evaluate(model.probeScript)
                if (used) return null
                if (value == null) {
                    timedOut = true
                    continue
                }
                if (model.generic) {
                    when (val seen = GenericForm.readProbe(value)) {
                        FormProbe.Captcha -> {
                            deps.log("sign-in $routerId: the login form asks for a code")
                            emit(SignInEvent.Captcha)
                            return null
                        }
                        FormProbe.NotFound -> candidate = null
                        is FormProbe.Found -> {
                            val key = "${seen.chain} ${seen.form.canonical()}"
                            if (candidate == key) return Found(model, current, seen)
                            candidate = key
                            candidateAt = deps.clock()
                        }
                    }
                    continue
                }
                when (value) {
                    "ok" -> return Found(model, current, null)
                    "signed-in" -> return searchOver(SearchEnd.SIGNED_IN)
                    "wait" -> {
                        starting = true
                        waiting = true
                    }
                }
            }
            val now = deps.clock()
            if (!timedOut && !probed) {
                probed = true
                since = now
            }
            // a form seen once gets time for its second look (but one that keeps changing not forever)
            val confirming = candidate != null && now - since < timings.detectWindowMs + 4 * timings.genericGapMs
            if (now - started >= timings.detectMaxMs ||
                (probed && !starting && !confirming && now - since >= timings.detectWindowMs)
            ) {
                break
            }
            delay(timings.probeIntervalMs)
        }
        if (used || origin == null) return null
        if (evaluate(passwordBoxScript(origin.toString())) == true && !used) {
            deps.log("sign-in $routerId: no model knows this login page")
            emit(SignInEvent.NotSupported)
            return null
        }
        return searchOver(SearchEnd.NO_FORM)
    }

    /** Only tells the app; a cancelled or claimed open says nothing. */
    private fun searchOver(end: SearchEnd): Nothing? {
        if (!used && !cancelled) deps.searchEnded(end)
        return null
    }

    // ------------------------------------------------------------------ authorisation

    private class Authorized(val facts: SignInFacts, val answer: ConfirmAnswer?, val mark: String?)

    private suspend fun currentBssid(): String? = deps.bssid.currentBssid()

    private fun certHex(target: Origin): String? = deps.certs.lookup(target.host, target.port)?.sha256?.toHex()

    /** Policy, confirmation and certificate pin. Null = no attempt (the outcome is already set). */
    private suspend fun authorize(
        address: RouterAddress,
        target: Origin,
        mark: String?,
        generic: Boolean,
        path: String?,
    ): Authorized? {
        val router = deps.routers.get(routerId)
        if (router == null || !router.hasPassword) return skip(SignInReason.NO_SAVED_SIGN_IN)
        val cert = if (target.https) deps.certs.lookup(target.host, target.port) else null
        val bssid = if (!target.https && router.bssid != null) currentBssid() else null
        val facts = SignInFacts(
            binding = router.binding,
            target = target,
            certSha256 = cert?.sha256?.toHex(),
            bssidBinding = router.bssid,
            bssid = bssid,
            pageChanged = router.pageFingerprint != null && router.pageFingerprint != mark,
            genericPage = generic,
            askBeforeSavedSignIn = deps.askBeforeSavedSignIn(),
            lastSignInFailed = router.lastSignInFailed,
        )
        var answer: ConfirmAnswer? = null
        when (val decision = SignInPolicy.decide(facts)) {
            is Decision.Skip -> return skip(decision.reason)
            Decision.Go -> {}
            is Decision.Confirm -> {
                for (reason in decision.reasons) {
                    val reply = CompletableDeferred<ConfirmAnswer>()
                    emit(
                        SignInEvent.AskConfirmation(
                            ConfirmRequest(
                                routerId = router.id,
                                name = router.name,
                                host = target.host,
                                user = router.user,
                                reason = reason,
                                path = if (reason == ConfirmReason.GENERIC_FORM_CHANGED) path else null,
                                unencrypted = !target.https,
                            ),
                            reply,
                        ),
                    )
                    val given = reply.await()
                    if (given == ConfirmAnswer.DENY) {
                        finish(SignInOutcome.Declined)
                        return null
                    }
                    if (answer == null) answer = given
                }
                // the question may have been open for minutes: it must still be about the same router
                if (target.https && certHex(target) != facts.certSha256) {
                    return skip(SignInReason.CERTIFICATE_CHANGED_AGAIN)
                }
                if (!target.https && router.bssid != null && currentBssid() != bssid) {
                    return skip(SignInReason.ROUTER_CHANGED)
                }
                if (routerOrigin(address) != target) return skip(SignInReason.PAGE_ORIGIN)
            }
        }
        if (cert != null) {
            try {
                deps.pin.arm(cert.ip, target.port, cert.sha256.copyOf())
            } catch (_: RuntimeException) {
                return skip(SignInReason.CERTIFICATE_UNKNOWN)
            }
            unpin = { deps.pin.disarm(cert.ip, target.port) }
        }
        return Authorized(facts, answer, mark)
    }

    private fun skip(reason: SignInReason): Nothing? {
        finish(SignInOutcome.Skipped(reason))
        return null
    }

    /** The saved password, or null after reporting that it has to be typed again. */
    private fun password(router: SavedRouter): CharArray? {
        val ref = router.passwordRef ?: return skip(SignInReason.NO_SAVED_SIGN_IN)
        return when (val stored = deps.vault.get(ref)) {
            is VaultResult.Password -> stored.chars
            VaultResult.ReenterPassword -> {
                deps.routers.passwordLost(routerId)
                emit(SignInEvent.PasswordNeeded)
                skip(SignInReason.PASSWORD_UNREADABLE)
            }
        }
    }

    // ------------------------------------------------------------------ form login

    private suspend fun runForm(address: RouterAddress) {
        val found = findForm(address) ?: return
        if (used) return
        used = true
        val model = found.model
        deps.log("sign-in $routerId: login form found (${model.id})")

        val router = deps.routers.get(routerId)
        if (router == null || !router.hasPassword) return finish(SignInOutcome.Skipped(SignInReason.NO_SAVED_SIGN_IN))
        // only the generic model knows what to do without a user name
        if (!model.generic && router.user.isEmpty()) return finish(SignInOutcome.Skipped(SignInReason.NO_USERNAME))

        val generic = found.generic
        val mark = if (generic != null) {
            GenericForm.sha256Hex("${model.id}\n${GenericForm.fingerprint(generic.form)}")
        } else {
            pageMark(model.id, found.origin.toString())
        }
        val path = generic?.let { GenericForm.normalizePath(it.form.framePath) }
        val auth = authorize(address, found.origin, mark, generic != null, path) ?: return
        submit(address, found, auth)
    }

    /** The secondary tamper check of a known model's login page: its title and password boxes. */
    private suspend fun pageMark(modelId: String, origin: String): String? {
        val seen = evaluate(pageMarkScript(origin)) as? Map<*, *> ?: return null
        return GenericForm.sha256Hex("$modelId\n${Json.canonical(seen)}")
    }

    private suspend fun submit(address: RouterAddress, found: Found, auth: Authorized) {
        val model = found.model
        val generic = found.generic
        val origin = found.origin.toString()
        val verifyMs = model.verifyTimeoutMs
        // generic: judged against what all frames showed BEFORE the submit (a frameset often
        // navigates a child frame only, so main-frame navigations say nothing)
        val before = if (generic != null) {
            look(model) ?: return finish(SignInOutcome.Skipped(SignInReason.PAGE_UNREADABLE))
        } else {
            null
        }
        if (routerOrigin(address) != found.origin) return finish(SignInOutcome.Skipped(SignInReason.PAGE_ORIGIN))

        // armed before the submit, so no navigation is missed
        val navigation = NavigationWatch(requireStart = true).also { watch = it }
        val channel = deps.page.openCredentialPort(origin)
            ?: return finish(SignInOutcome.Skipped(SignInReason.CHANNEL_UNAVAILABLE))
        port = channel
        if (!CredentialHelper.isReady(withTimeoutOrNull(timings.readyTimeoutMs) { channel.receive() })) {
            return finish(SignInOutcome.Skipped(SignInReason.NO_READY))
        }

        // decrypted only now, and held only for the send
        val router = deps.routers.get(routerId) ?: return finish(SignInOutcome.Skipped(SignInReason.NO_SAVED_SIGN_IN))
        val secret = password(router) ?: return
        try {
            if (routerOrigin(address) != found.origin) return finish(SignInOutcome.Skipped(SignInReason.PAGE_ORIGIN))
            if (navigation.started.isCompleted) return finish(SignInOutcome.Skipped(SignInReason.PAGE_DOM))
            signedInUser = router.user
            emit(SignInEvent.SigningIn(router.user))
            // the listener may have closed the router
            if (result != null) return
            channel.send(CredentialHelper.payload(model.id, router.user, secret, origin, generic?.form?.canonical()))
            sent = true
        } finally {
            secret.fill('\u0000')
        }

        val deadline = deps.clock() + verifyMs
        val verdict = awaitVerdict(channel, navigation, verifyMs)
        channel.close()
        if (verdict != null && verdict != "ok") {
            // the helper answered that NOTHING was sent
            sent = false
            val reason = when (verdict) {
                "origin" -> SignInReason.PAGE_ORIGIN
                "disabled" -> SignInReason.PAGE_DISABLED
                else -> SignInReason.PAGE_DOM
            }
            return finish(SignInOutcome.Skipped(reason))
        }

        if (generic != null) {
            when (verifyGeneric(model, before!!, generic, verifyMs)) {
                null -> succeed(auth)
                SignInReason.NO_VERDICT -> unsure(generic = true)
                else -> fail(SignInReason.REJECTED)
            }
            return
        }
        val verifyState = model.verifyStateScript
        val failure = if (verifyState != null) {
            verifyState(verifyState, found.origin, navigation, verifyMs)
        } else {
            verifyForm(model, found.origin, navigation, deadline, verifyMs)
        }
        when (failure) {
            null -> succeed(auth)
            // the password was not judged: nothing is paused, the next open tries again
            SignInReason.BUSY -> {
                emit(SignInEvent.Busy)
                finish(SignInOutcome.Skipped(SignInReason.BUSY))
            }
            else -> fail(failure)
        }
    }

    /**
     * The helper's verdict. Null when none came: the submit navigated and took the page with it, so
     * it is taken as sent and verification decides.
     */
    private suspend fun awaitVerdict(channel: CredentialPort, navigation: NavigationWatch, timeoutMs: Long): String? =
        coroutineScope {
            val reply = async {
                var message = channel.receive()
                while (message != null && CredentialHelper.verdict(message) == null) message = channel.receive()
                CredentialHelper.verdict(message)
            }
            val gone = async<String?> {
                navigation.started.await()
                delay(timings.verdictGraceMs)
                null
            }
            val verdict = withTimeoutOrNull(timeoutMs) {
                select<String?> {
                    reply.onAwait { it }
                    gone.onAwait { it }
                }
            }
            reply.cancel()
            gone.cancel()
            verdict
        }

    private fun judge(navigation: Navigation, origin: Origin?): SignInReason? = when {
        navigation.status == LOAD_FAILED -> SignInReason.LOAD_ERROR
        navigation.status >= 400 -> SignInReason.HTTP_ERROR
        origin != null && Origin.of(navigation.url) != origin -> SignInReason.LEFT_ORIGIN
        else -> null
    }

    /** Success = a main-frame navigation to post-login content that stays there. Null = success. */
    private suspend fun verifyForm(
        model: SignInModel,
        origin: Origin,
        navigation: NavigationWatch,
        deadline: Long,
        verifyMs: Long,
    ): SignInReason? {
        var page = navigation.next(deadline - deps.clock()) ?: return SignInReason.STILL_ON_LOGIN
        repeat(MAX_HOPS) {
            judge(page, origin)?.let { return it }
            // generous on purpose: a failure page that bounces back late must not read as success
            val further = navigation.next(min(timings.settleMs, verifyMs))
            if (further != null) {
                page = further
            } else if (!deps.page.isMainFrameLoaded()) {
                // still loading: a half-parsed login page must not read as "the form is gone"
                page = navigation.next(verifyMs) ?: return SignInReason.STILL_ON_LOGIN
            } else {
                return if (evaluate(model.loginFormShownScript) == false) null else SignInReason.STILL_ON_LOGIN
            }
        }
        return SignInReason.STILL_ON_LOGIN
    }

    /**
     * Single-page apps swap views in place, so the page itself says what happened. Polled until it
     * reports success that holds for the settle time, or failure. Null = success.
     */
    private suspend fun verifyState(
        script: String,
        origin: Origin,
        navigation: NavigationWatch,
        verifyMs: Long,
    ): SignInReason? {
        val deadline = deps.clock() + verifyMs
        var loggedInSince: Long? = null
        while (deps.clock() < deadline) {
            delay(timings.probeIntervalMs)
            while (true) {
                val page = navigation.poll() ?: break
                judge(page, origin)?.let { return it }
            }
            when (evaluate(script)) {
                "failed" -> return SignInReason.REJECTED
                "busy" -> return SignInReason.BUSY
                "logged-in" -> {
                    val since = loggedInSince ?: deps.clock().also { loggedInSince = it }
                    if (deps.clock() - since >= timings.settleMs) return null
                }
                else -> loggedInSince = null
            }
        }
        return SignInReason.STILL_ON_LOGIN
    }

    private suspend fun look(model: SignInModel): PageLook? = GenericForm.readLook(evaluate(model.observeScript!!))

    /**
     * Generic logins, judged from all same-origin frames. Rejected: the password box still there
     * with new error text beside it, back after a reload, or never leaving. Success (null): the box
     * gone AND a new document or a substantially different page, for the settle time. A smaller
     * page with new error text, and anything else, is [SignInReason.NO_VERDICT].
     */
    private suspend fun verifyGeneric(
        model: SignInModel,
        before: PageLook,
        form: FormProbe.Found,
        verifyMs: Long,
    ): SignInReason? {
        val started = deps.clock()
        var gone: Long? = null
        var back: Long? = null
        var doubt: Long? = null
        while (deps.clock() - started < verifyMs) {
            delay(timings.probeIntervalMs)
            val now = look(model)
            val seen = now?.let { GenericForm.compare(before, it, form.form, form.chain) }
            if (seen?.newError == true) return SignInReason.REJECTED
            val time = deps.clock()
            if (seen == null || seen.loading) {
                gone = null
                back = null
                doubt = null
                continue
            }
            if (seen.password) {
                gone = null
                doubt = null
                if (seen.formReloaded) {
                    if (time - (back ?: time.also { back = it }) >= timings.settleMs) return SignInReason.REJECTED
                } else if (time - started >= timings.stillThereMs) {
                    return SignInReason.REJECTED
                }
                continue
            }
            back = null
            if (seen.errorPage) {
                gone = null
                if (time - (doubt ?: time.also { doubt = it }) >= timings.settleMs) return SignInReason.NO_VERDICT
                continue
            }
            doubt = null
            if (!seen.progressed) {
                gone = null
                continue
            }
            if (time - (gone ?: time.also { gone = it }) >= timings.settleMs) return null
        }
        return SignInReason.NO_VERDICT
    }

    // ------------------------------------------------------------------ HTTP Basic / Digest

    private suspend fun runAuth(address: RouterAddress, realm: String) {
        // without the address there is no telling whether this is https, so nothing to pin
        val target = routerOrigin(address) ?: return finish(SignInOutcome.Skipped(SignInReason.PAGE_UNREADABLE))
        val mark = GenericForm.sha256Hex("http-auth\n$realm")
        val auth = authorize(address, target, mark, generic = false, path = null) ?: return
        val router = deps.routers.get(routerId) ?: return finish(SignInOutcome.Skipped(SignInReason.NO_SAVED_SIGN_IN))
        val secret = password(router) ?: return
        // the challenge pauses a load whose start may be long past: its finish counts without one
        val navigation = NavigationWatch(requireStart = false).also { watch = it }
        try {
            signedInUser = router.user
            emit(SignInEvent.SigningIn(router.user))
            sent = true
            authSupplied = true
            replyAuth(AuthReply.Supply(router.user, secret))
        } finally {
            secret.fill('\u0000')
        }

        var page = navigation.next(timings.authVerifyMs) ?: return fail(SignInReason.NO_ANSWER)
        // a rejected password comes back as another challenge (onHttpAuth): give it the settle time
        repeat(MAX_HOPS) {
            judge(page, null)?.let { return fail(it) }
            page = navigation.next(timings.settleMs) ?: return succeed(auth)
        }
        succeed(auth)
    }

    // ------------------------------------------------------------------ outcomes

    private fun succeed(auth: Authorized) {
        if (result != null) return
        val facts = auth.facts
        val binding = SignInPolicy.bindingAfterSuccess(facts, auth.answer)
        val rememberPage = SignInPolicy.mayRememberPage(facts, auth.answer)
        deps.routers.learn(routerId) { router ->
            router.copy(
                binding = binding ?: router.binding,
                bssid = if (auth.answer == ConfirmAnswer.ALLOW_AND_UPDATE && router.bssid != null) {
                    BssidBinding.create(facts.bssid) ?: router.bssid
                } else {
                    router.bssid
                },
                pageFingerprint = if (rememberPage && auth.mark != null) auth.mark else router.pageFingerprint,
                lastSignInFailed = false,
            )
        }
        finish(SignInOutcome.Success)
    }

    private fun fail(reason: SignInReason) {
        if (result != null) return
        deps.routers.learn(routerId) { it.copy(lastSignInFailed = true) }
        finish(SignInOutcome.Failed(reason))
    }

    /** Nothing is remembered, and the next open asks before sending anything. */
    private fun unsure(generic: Boolean) {
        if (result != null) return
        deps.routers.learn(routerId) {
            it.copy(pageFingerprint = if (generic) null else it.pageFingerprint, lastSignInFailed = true)
        }
        finish(SignInOutcome.Uncertain(SignInReason.NO_VERDICT))
    }

    private fun finish(outcome: SignInOutcome) {
        if (result != null) return
        result = outcome
        releasePin()
        port?.close()
        port = null
        watch = null
        deps.log("sign-in $routerId: $outcome")
        if (outcome == SignInOutcome.Success) emit(SignInEvent.SignedInAutomatically(signedInUser))
        emit(SignInEvent.Finished(outcome))
        done.complete(outcome)
    }

    private fun releasePin() {
        val release = unpin ?: return
        unpin = null
        release()
    }

    private fun emit(event: SignInEvent) {
        if (!cancelled) deps.events(event)
    }

    // ------------------------------------------------------------------ navigation

    private class Navigation(val url: String, val status: Int)

    /** The finished main-frame navigations since it was armed, queued so that none is missed. */
    private class NavigationWatch(private val requireStart: Boolean) {
        private val navigations = Channel<Navigation>(Channel.UNLIMITED)

        /** completes when a page starts to load */
        val started = CompletableDeferred<Unit>()
        private var loading = false

        fun accept(event: PageEvent) {
            when (event) {
                is PageEvent.Started -> {
                    loading = true
                    started.complete(Unit)
                }
                // a finish counts only for a load that started since arming
                is PageEvent.Finished -> {
                    if (loading || !requireStart) navigations.trySend(Navigation(event.url, 200))
                    loading = false
                }
                // in-page navigation (pushState); during a load it is just that load's own entry
                is PageEvent.HistoryChanged -> {
                    if (!loading && requireStart) navigations.trySend(Navigation(event.url, 200))
                }
                is PageEvent.HttpError -> if (event.status >= 400) {
                    loading = false
                    navigations.trySend(Navigation(event.url, event.status))
                }
                is PageEvent.LoadError -> {
                    loading = false
                    navigations.trySend(Navigation(event.url, LOAD_FAILED))
                }
            }
        }

        fun poll(): Navigation? = navigations.tryReceive().getOrNull()

        suspend fun next(timeoutMs: Long): Navigation? =
            poll() ?: if (timeoutMs <= 0) null else withTimeoutOrNull(timeoutMs) { navigations.receive() }
    }

    private companion object {
        const val LOAD_FAILED = -1
        const val MAX_HOPS = 6

        /** main frame only; hidden password boxes (settings pages keep some) do not count */
        fun passwordBoxScript(origin: String) = """
            (function () {
              if (window.top !== window || window.location.origin !== ${Json.scriptLiteral(origin)}) return false;
              return Array.prototype.some.call(document.querySelectorAll('input[type="password"]'), function (el) { return el.getClientRects().length > 0; });
            })()
        """.trimIndent()

        fun pageMarkScript(origin: String) = """
            (function () {
              if (window.top !== window || window.location.origin !== ${Json.scriptLiteral(origin)}) return null;
              var boxes = Array.prototype.map.call(document.querySelectorAll('input[type="password"]'), function (el) {
                return String(el.id || '') + '|' + String(el.getAttribute('name') || '');
              });
              return { title: String(document.title).slice(0, 200), boxes: boxes.sort().slice(0, 20) };
            })()
        """.trimIndent()
    }
}
