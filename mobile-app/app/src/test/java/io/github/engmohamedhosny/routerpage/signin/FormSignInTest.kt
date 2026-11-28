package io.github.engmohamedhosny.routerpage.signin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormSignInTest {

    /** An HG531 page whose submit navigates to [then]. */
    private fun hg531(h: Harness, then: String = "$HTTPS/html/content.html", status: Int = 200): SignInOrchestrator {
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        val signIn = h.open()
        h.page.onSubmit = { h.navigate(signIn, then, status = status) }
        return signIn
    }

    private fun zyxel(h: Harness, vararg states: String): SignInOrchestrator {
        h.page.probes["zyxel-spa"] = { "\"ok\"" }
        var index = 0
        h.page.verifyState = { "\"${states[minOf(index++, states.size - 1)]}\"" }
        return h.open()
    }

    private fun run(h: Harness, signIn: SignInOrchestrator) {
        h.load(signIn)
        h.clock.run()
    }

    // ---------------------------------------------------------------- full-page logins

    @Test
    fun successIsVerifiedBeforeItIsReported() {
        val h = Harness()
        run(h, hg531(h))

        assertEquals(SignInOutcome.Success, h.outcome)
        assertEquals(listOf("SigningIn", "SignedInAutomatically", "Finished"), h.events.map { it.javaClass.simpleName })
        // verified only after the settle time with no further navigation
        assertTrue(h.eventTimes[1] >= 1500)
        assertEquals(1, h.page.payloads.size)
        assertEquals(listOf(HTTPS), h.page.portOrigins)
        assertTrue(h.page.ports.single().closed)
        assertEquals(listOf("arm $HOST:443 0101", "disarm $HOST:443"), h.pin.log)
        assertEquals(TrustBinding(HOST, "https", 443, Harness.CERT.toHex()), h.router.binding)
        assertNotNull(h.router.pageFingerprint)
        assertFalse(h.router.unencrypted)
        assertTrue(h.log.last().endsWith(": success"))
    }

    @Test
    fun thePayloadCarriesTheCredentialAndNoScriptOrLogDoes() {
        val h = Harness()
        run(h, hg531(h))

        val payload = Json.parse(h.page.payloads.single()) as Map<*, *>
        assertEquals(
            mapOf("modelId" to "huawei-hg531", "user" to "admin", "password" to PASSWORD, "origin" to HTTPS),
            payload,
        )
        assertTrue(h.page.scripts.none { "s3cret" in it })
        assertTrue(h.log.none { "s3cret" in it })
    }

    @Test
    fun theLoginFormStillShownIsAFailureAndTheNextOpenAsks() {
        val h = Harness()
        h.page.loginFormShown = { "true" }
        run(h, hg531(h, "$HTTPS/"))

        assertEquals(SignInOutcome.Failed(SignInReason.STILL_ON_LOGIN), h.outcome)
        assertEquals(0, h.count<SignInEvent.SignedInAutomatically>())
        assertTrue(h.router.lastSignInFailed)
        assertNull(h.router.binding)
        h.assertPinReleased()

        h.events.clear()
        h.answer = { ConfirmAnswer.DENY }
        run(h, hg531(h))
        assertEquals(ConfirmReason.ASK, h.questions.single().request.reason)
        assertEquals(SignInOutcome.Declined, h.outcome)
        assertEquals(1, h.page.payloads.size)
    }

    @Test
    fun anErrorStatusALoadErrorAndLeavingTheRouterAreFailures() {
        val status = Harness()
        run(status, hg531(status, status = 403))
        assertEquals(SignInOutcome.Failed(SignInReason.HTTP_ERROR), status.outcome)

        val left = Harness()
        run(left, hg531(left, "http://$HOST/index.html"))
        assertEquals(SignInOutcome.Failed(SignInReason.LEFT_ORIGIN), left.outcome)

        val error = Harness()
        error.page.probes["huawei-hg531"] = { "\"ok\"" }
        val signIn = error.open()
        error.page.onSubmit = { error.clock.after(100) { signIn.onPageEvent(PageEvent.LoadError("$HTTPS/login.cgi")) } }
        run(error, signIn)
        assertEquals(SignInOutcome.Failed(SignInReason.LOAD_ERROR), error.outcome)
        listOf(status, left, error).forEach { it.assertPinReleased() }
    }

    @Test
    fun noNavigationAtAllFailsAtTheModelsLimit() {
        val h = Harness()
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        run(h, h.open())

        assertEquals(SignInOutcome.Failed(SignInReason.STILL_ON_LOGIN), h.outcome)
        assertEquals(10_000L, h.eventTimes.last())
        h.assertPinReleased()
    }

    @Test
    fun aBounceBackToTheFormWithinTheSettleTimeIsJudged() {
        val h = Harness()
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        var shown = "false"
        h.page.loginFormShown = { shown }
        val signIn = h.open()
        h.page.onSubmit = {
            h.navigate(signIn, "$HTTPS/index/login.cgi")
            h.clock.after(1000) { shown = "true" }
            h.navigate(signIn, "$HTTPS/", inMs = 1000)
        }
        run(h, signIn)

        assertEquals(SignInOutcome.Failed(SignInReason.STILL_ON_LOGIN), h.outcome)
    }

    @Test
    fun aPageStillLoadingAfterTheSettleTimeIsWaitedFor() {
        val h = Harness()
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        var shown = "false"
        h.page.loginFormShown = { shown }
        val signIn = h.open()
        h.page.onSubmit = {
            h.navigate(signIn, "$HTTPS/index/login.cgi")
            h.clock.after(600) {
                h.page.loaded = false
                signIn.onPageEvent(PageEvent.Started("$HTTPS/"))
            }
            h.clock.after(5000) {
                h.page.loaded = true
                shown = "true"
                signIn.onPageEvent(PageEvent.Finished("$HTTPS/"))
            }
        }
        run(h, signIn)

        assertEquals(SignInOutcome.Failed(SignInReason.STILL_ON_LOGIN), h.outcome)
    }

    // ---------------------------------------------------------------- one attempt, verdicts

    @Test
    fun oneAttemptPerOpenWhateverThePageDoesNext() {
        val h = Harness()
        h.page.loginFormShown = { "true" }
        val signIn = hg531(h)
        run(h, signIn)
        repeat(3) {
            h.load(signIn)
            h.clock.run()
        }

        assertEquals(1, h.page.payloads.size)
        assertEquals(1, h.count<SignInEvent.Finished>())
        assertTrue(signIn.attempted)
        assertTrue(signIn.outcome.isCompleted)
    }

    @Test
    fun aRefusalVerdictMeansNothingWasSentAndNothingIsRemembered() {
        val expected = mapOf(
            "origin" to SignInReason.PAGE_ORIGIN,
            "dom" to SignInReason.PAGE_DOM,
            "disabled" to SignInReason.PAGE_DISABLED,
        )
        for ((verdict, reason) in expected) {
            val h = Harness()
            h.page.probes["huawei-hg531"] = { "\"ok\"" }
            h.page.verdict = verdict
            run(h, h.open())

            assertEquals(SignInOutcome.Skipped(reason), h.outcome)
            assertFalse(h.router.lastSignInFailed)
            h.assertPinReleased()
        }
    }

    @Test
    fun withoutReadyWithinASecondThePasswordIsNeverSent() {
        val h = Harness()
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        h.page.ready = null
        run(h, h.open())

        assertEquals(SignInOutcome.Skipped(SignInReason.NO_READY), h.outcome)
        assertEquals(1000L, h.eventTimes.last())
        assertTrue(h.page.payloads.isEmpty())
        assertEquals(0, h.count<SignInEvent.SigningIn>())
        assertFalse(h.router.lastSignInFailed)
        h.assertPinReleased()
    }

    @Test
    fun aWebViewWithoutTheChannelSkips() {
        val h = Harness()
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        h.page.channelAvailable = false
        run(h, h.open())

        assertEquals(SignInOutcome.Skipped(SignInReason.CHANNEL_UNAVAILABLE), h.outcome)
        h.assertPinReleased()
    }

    @Test
    fun aSubmitThatTakesThePageWithItIsStillVerified() {
        val h = Harness()
        h.page.verdict = null
        run(h, hg531(h))

        assertEquals(SignInOutcome.Success, h.outcome)
        // the grace after the navigation started, not the whole limit
        assertTrue("took ${h.clock.now}", h.clock.now < 3000)
    }

    @Test
    fun noUsernameSavedAndNoPasswordSaved() {
        val noUser = Harness(user = "")
        run(noUser, hg531(noUser))
        assertEquals(SignInOutcome.Skipped(SignInReason.NO_USERNAME), noUser.outcome)

        val noPassword = Harness(password = null)
        run(noPassword, hg531(noPassword))
        assertTrue(noPassword.events.isEmpty())
        assertTrue(noPassword.page.scripts.isEmpty())
    }

    @Test
    fun anUnreadableVaultEntryAsksForThePasswordAgain() {
        val h = Harness()
        h.keys.broken = true
        run(h, hg531(h))

        assertEquals(1, h.count<SignInEvent.PasswordNeeded>())
        assertEquals(SignInOutcome.Skipped(SignInReason.PASSWORD_UNREADABLE), h.outcome)
        assertTrue(h.page.payloads.isEmpty())
        assertFalse(h.router.hasPassword)
        h.assertPinReleased()
    }

    // ---------------------------------------------------------------- single-page app

    @Test
    fun theSpaSucceedsOnceLoggedInHolds() {
        val h = Harness()
        run(h, zyxel(h, "login-form", "pending", "logged-in"))

        assertEquals(SignInOutcome.Success, h.outcome)
        assertTrue(h.clock.now >= 1500 + 2 * 150)
        h.assertPinReleased()
    }

    @Test
    fun loggedInThatDoesNotHoldIsNotSuccess() {
        val h = Harness()
        run(h, zyxel(h, "logged-in", "logged-in", "failed"))

        assertEquals(SignInOutcome.Failed(SignInReason.REJECTED), h.outcome)
        assertTrue(h.router.lastSignInFailed)
        h.assertPinReleased()
    }

    @Test
    fun busyIsReportedAsItselfAndPausesNothing() {
        val h = Harness()
        run(h, zyxel(h, "pending", "busy"))

        assertEquals(1, h.count<SignInEvent.Busy>())
        assertEquals(SignInOutcome.Skipped(SignInReason.BUSY), h.outcome)
        assertFalse(h.router.lastSignInFailed)
        h.assertPinReleased()
    }

    @Test
    fun aSpaThatNeverAnswersFailsAtTwentySeconds() {
        val h = Harness()
        run(h, zyxel(h, "pending"))

        assertEquals(SignInOutcome.Failed(SignInReason.STILL_ON_LOGIN), h.outcome)
        assertTrue(h.clock.now in 20_000L..20_200L)
    }

    // ---------------------------------------------------------------- looking for the form

    @Test
    fun probesAreRepeatedAboutEvery150MsForTwoAndAHalfSeconds() {
        val h = Harness()
        val signIn = h.open()
        run(h, signIn)

        assertEquals(0L, h.page.probeTimes[0])
        assertEquals(150L, h.page.probeTimes[1])
        assertEquals(2550L, h.page.probeTimes.last())
        assertTrue(h.events.isEmpty())
        assertFalse(signIn.attempted)
        assertTrue(h.pin.log.isEmpty())
    }

    @Test
    fun anAppStillStartingGetsUpToTwentySeconds() {
        val late = Harness()
        late.page.probes["zyxel-spa"] = { if (late.clock.now < 8000) "\"wait\"" else "\"ok\"" }
        late.page.verifyState = { "\"logged-in\"" }
        run(late, late.open())
        assertEquals(SignInOutcome.Success, late.outcome)

        val never = Harness()
        never.page.probes["zyxel-spa"] = { "\"wait\"" }
        run(never, never.open())
        assertTrue(never.events.isEmpty())
        assertTrue(never.page.probeTimes.last() in 19_800L..20_100L)
    }

    @Test
    fun aMoveToHttpsDuringTheSearchIsFollowed() {
        val h = Harness()
        h.page.origin = HTTP
        h.page.probes["zyxel-spa"] = { if (h.page.origin == HTTPS) "\"ok\"" else "\"wait\"" }
        h.page.verifyState = { "\"logged-in\"" }
        h.clock.after(1000) { h.page.origin = HTTPS }
        run(h, h.open())

        assertEquals(SignInOutcome.Success, h.outcome)
        assertEquals(listOf(HTTPS), h.page.portOrigins)
        // the http copy of the generic model never ran while the app said "wait"
        assertTrue(h.page.scripts.none { "function detect()" in it && "\"$HTTP\"" in it })
    }

    @Test
    fun signedInAlreadyIsLeftAlone() {
        val h = Harness()
        h.page.probes["zyxel-spa"] = { "\"signed-in\"" }
        h.page.passwordBox = { "true" }
        run(h, h.open())

        assertTrue(h.events.isEmpty())
        assertEquals(0L, h.clock.now)
        assertEquals(listOf(SearchEnd.SIGNED_IN), h.searchEnds)
    }

    @Test
    fun aPageWithNoFormEndsTheSearchOnce() {
        val h = Harness()
        val signIn = h.open()
        run(h, signIn)
        h.load(signIn)
        h.clock.run()

        assertTrue(h.events.isEmpty())
        assertEquals(listOf(SearchEnd.NO_FORM), h.searchEnds)
    }

    @Test
    fun aCancelledSearchSaysNothing() {
        val h = Harness()
        val signIn = h.open()
        h.load(signIn)
        signIn.cancel()
        h.clock.run()

        assertTrue(h.searchEnds.isEmpty())
    }

    @Test
    fun anUnknownLoginPageIsReportedOncePerOpen() {
        val h = Harness()
        h.page.passwordBox = { "true" }
        val signIn = h.open()
        run(h, signIn)
        h.load(signIn)
        h.clock.run()

        assertEquals(listOf<SignInEvent>(SignInEvent.NotSupported), h.events)
        // the event says it: no second word about the same search
        assertTrue(h.searchEnds.isEmpty())
        assertFalse(signIn.attempted)
        assertTrue(h.page.payloads.isEmpty())
    }

    @Test
    fun aTimedOutFirstProbeDoesNotSkipAKnownModel() {
        val h = Harness()
        h.page.probes["huawei-hg531"] = {
            // JSON null simulates evaluate() returning null (timeout) past detectWindowMs (2500 ms)
            if (h.clock.now < 3_000L) "null" else "\"ok\""
        }
        h.page.passwordBox = { "true" }
        val signIn = h.open()
        h.page.onSubmit = { h.navigate(signIn, "$HTTPS/html/content.html") }
        run(h, signIn)

        assertEquals(SignInOutcome.Success, h.outcome)
        assertEquals(0, h.count<SignInEvent.NotSupported>())
    }

    @Test
    fun anErrorPageOrAnotherHostDoesNotUseUpTheSearch() {
        val h = Harness()
        val signIn = hg531(h)
        signIn.onPageEvent(PageEvent.Started("$HTTPS/"))
        signIn.onPageEvent(PageEvent.LoadError("$HTTPS/"))
        signIn.onPageEvent(PageEvent.Finished("$HTTPS/"))
        signIn.onPageEvent(PageEvent.Finished("about:blank"))
        signIn.onPageEvent(PageEvent.Finished("https://192.168.1.1/"))
        h.clock.run()
        assertTrue(h.page.scripts.isEmpty())
        // the error page and the other host; about:blank is not a page
        assertEquals(listOf(SearchEnd.NOT_SEARCHED, SearchEnd.NOT_SEARCHED), h.searchEnds)

        run(h, signIn)
        assertEquals(SignInOutcome.Success, h.outcome)
    }

    @Test
    fun aCaptchaIsLeftToTheUserAndUsesNoAttempt() {
        val h = Harness()
        h.page.probes["generic-form"] = { """{"verdict":"captcha"}""" }
        val signIn = h.open()
        run(h, signIn)

        assertEquals(listOf<SignInEvent>(SignInEvent.Captcha), h.events)
        assertFalse(signIn.attempted)
        assertTrue(h.page.payloads.isEmpty())
    }

    // ---------------------------------------------------------------- cancel

    @Test
    fun cancelAfterTheSubmitReleasesThePinAndMakesTheNextOpenAsk() {
        val h = Harness()
        val signIn = zyxel(h, "pending")
        h.clock.after(500) { signIn.cancel() }
        run(h, signIn)

        h.assertPinReleased()
        assertTrue(h.router.lastSignInFailed)
        assertEquals(0, h.count<SignInEvent.Finished>())
        assertTrue(signIn.outcome.isCompleted)
        assertTrue(h.page.ports.single().closed)
    }

    @Test
    fun cancelWhileAskingSendsNothing() {
        val h = Harness()
        h.askBefore = true
        h.answer = { null }
        val signIn = hg531(h)
        h.clock.after(500) { signIn.cancel() }
        run(h, signIn)
        h.questions.single().answer(ConfirmAnswer.ALLOW)
        h.clock.run()

        assertTrue(h.page.payloads.isEmpty())
        assertTrue(h.pin.log.isEmpty())
        assertFalse(h.router.lastSignInFailed)
    }

    @Test
    fun closingTheRouterFromTheSigningInEventSendsNothing() {
        val h = Harness()
        lateinit var signIn: SignInOrchestrator
        h.onEvent = { if (it is SignInEvent.SigningIn) signIn.cancel() }
        signIn = hg531(h)
        run(h, signIn)

        assertTrue(h.page.payloads.isEmpty())
        assertFalse(h.router.lastSignInFailed)
        h.assertPinReleased()
    }

    @Test
    fun cancellingTheScopeReleasesThePin() {
        val h = Harness()
        val signIn = zyxel(h, "pending")
        h.clock.after(500) { h.scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
        run(h, signIn)

        h.assertPinReleased()
        assertEquals(2, h.pin.log.size)
    }

    @Test
    fun aDriverThatThrowsDuringVerificationReleasesThePin() {
        val h = Harness()
        h.page.probes["zyxel-spa"] = { "\"ok\"" }
        val signIn = h.open()
        h.page.onSubmit = { throw IllegalStateException("port gone: $PASSWORD") }
        run(h, signIn)

        h.assertPinReleased()
        assertTrue(h.log.none { "s3cret" in it })
        assertNotNull(h.outcome)
    }
}
