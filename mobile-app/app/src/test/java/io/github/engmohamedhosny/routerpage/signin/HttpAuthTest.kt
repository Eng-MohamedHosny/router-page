package io.github.engmohamedhosny.routerpage.signin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpAuthTest {

    private class Challenge {
        var replies = 0
        var user: String? = null
        var password: String? = null
        var chars: CharArray? = null
        var manual = false

        val reply: (AuthReply) -> Unit = {
            replies++
            when (it) {
                is AuthReply.Supply -> {
                    user = it.user
                    password = String(it.password)
                    chars = it.password
                }
                AuthReply.Manual -> manual = true
            }
        }
    }

    private fun challenge(signIn: SignInOrchestrator, host: String = HOST) =
        Challenge().also { signIn.onHttpAuth(host, "Router", it.reply) }

    @Test
    fun theCredentialIsSuppliedOnceAndVerifiedByACleanFinish() {
        val h = Harness()
        val signIn = h.open()
        signIn.onPageEvent(PageEvent.Started("$HTTPS/"))
        val first = challenge(signIn)
        h.clock.after(200) { signIn.onPageEvent(PageEvent.Finished("$HTTPS/")) }
        h.clock.run()

        assertEquals("admin", first.user)
        assertEquals(PASSWORD, first.password)
        assertEquals(1, first.replies)
        assertTrue("the password was not zeroed", first.chars!!.all { it == '\u0000' })
        assertEquals(SignInOutcome.Success, h.outcome)
        assertEquals(1700L, h.clock.now)
        assertEquals(listOf("arm $HOST:443 0101", "disarm $HOST:443"), h.pin.log)
        assertTrue(h.page.scripts.isEmpty())
        assertTrue(h.log.none { "s3cret" in it })
    }

    @Test
    fun aSecondChallengeIsAWrongPasswordAndIsNeverAnswered() {
        val h = Harness()
        val signIn = h.open()
        challenge(signIn)
        h.clock.run(untilMs = 100)
        val second = challenge(signIn, "$HOST:443")
        val third = challenge(signIn)
        h.clock.run()

        assertTrue(second.manual)
        assertTrue(third.manual)
        assertEquals(SignInOutcome.Failed(SignInReason.WRONG_PASSWORD), h.outcome)
        assertTrue(h.router.lastSignInFailed)
        assertEquals(1, h.count<SignInEvent.Finished>())
        h.assertPinReleased()
    }

    @Test
    fun aChallengeJustAfterTheCleanFinishStillCountsAgainstIt() {
        val h = Harness()
        val signIn = h.open()
        challenge(signIn)
        h.clock.after(100) { signIn.onPageEvent(PageEvent.Finished("$HTTPS/")) }
        h.clock.after(600) { challenge(signIn) }
        h.clock.run()

        assertEquals(SignInOutcome.Failed(SignInReason.WRONG_PASSWORD), h.outcome)
    }

    @Test
    fun anErrorPageAndNoAnswerAreFailures() {
        val error = Harness()
        val signIn = error.open()
        challenge(signIn)
        error.clock.after(100) {
            signIn.onPageEvent(PageEvent.HttpError("$HTTPS/", 403))
            signIn.onPageEvent(PageEvent.Finished("$HTTPS/"))
        }
        error.clock.run()
        assertEquals(SignInOutcome.Failed(SignInReason.HTTP_ERROR), error.outcome)

        val silent = Harness()
        challenge(silent.open())
        silent.clock.run()
        assertEquals(SignInOutcome.Failed(SignInReason.NO_ANSWER), silent.outcome)
        assertEquals(10_000L, silent.clock.now)
        silent.assertPinReleased()
    }

    @Test
    fun anotherHostOrAnUnsavedPasswordIsNotAnsweredAndUsesNoAttempt() {
        val h = Harness()
        val signIn = h.open()
        val other = challenge(signIn, "192.168.1.1")
        assertTrue(other.manual)
        assertFalse(signIn.attempted)

        val none = Harness(password = null).open()
        assertTrue(challenge(none).manual)
        assertFalse(none.attempted)
    }

    @Test
    fun plainHttpAsksBeforeTheChallengeIsAnswered() {
        val h = Harness()
        h.page.origin = HTTP
        h.answer = { null }
        val signIn = h.open()
        val first = challenge(signIn)
        h.clock.run()
        assertEquals(0, first.replies)

        // a parallel challenge while the question is open is not a rejection
        val parallel = challenge(signIn)
        assertTrue(parallel.manual)
        assertTrue(h.events.none { it is SignInEvent.Finished })

        h.questions.single().answer(ConfirmAnswer.ALLOW)
        h.clock.after(100) { signIn.onPageEvent(PageEvent.Finished("$HTTP/")) }
        h.clock.run()
        assertEquals(PASSWORD, first.password)
        assertEquals(SignInOutcome.Success, h.outcome)
        assertTrue(h.pin.log.isEmpty())
    }

    @Test
    fun denyingOrCancellingStillAnswersTheChallenge() {
        val denied = Harness()
        denied.page.origin = HTTP
        denied.answer = { ConfirmAnswer.DENY }
        val first = challenge(denied.open())
        denied.clock.run()
        assertTrue(first.manual)
        assertEquals(1, first.replies)
        assertEquals(SignInOutcome.Declined, denied.outcome)

        val cancelled = Harness()
        cancelled.page.origin = HTTP
        cancelled.answer = { null }
        val signIn = cancelled.open()
        val second = challenge(signIn)
        cancelled.clock.after(100) { signIn.cancel() }
        cancelled.clock.run()
        assertTrue(second.manual)
        assertEquals(1, second.replies)

        val early = Harness()
        val unstarted = early.open()
        val third = challenge(unstarted)
        unstarted.cancel()
        early.clock.run()
        assertEquals(1, third.replies)
        assertTrue(third.manual)
    }

    @Test
    fun aRealmThatChangedAsks() {
        val h = Harness()
        val first = h.open()
        challenge(first)
        h.clock.after(100) { first.onPageEvent(PageEvent.Finished("$HTTPS/")) }
        h.clock.run()

        h.answer = { ConfirmAnswer.DENY }
        val signIn = h.open()
        signIn.onHttpAuth(HOST, "Another realm") {}
        h.clock.run()

        assertEquals(ConfirmReason.PAGE_CHANGED, h.questions.single().request.reason)
    }

    @Test
    fun theFormSearchStopsOnceTheChallengeClaimsTheAttempt() {
        val h = Harness()
        h.page.passwordBox = { "true" }
        val signIn = h.open()
        h.load(signIn)
        h.clock.run(untilMs = 300)
        challenge(signIn)
        h.clock.after(100) { signIn.onPageEvent(PageEvent.Finished("$HTTPS/")) }
        h.clock.run()

        assertEquals(0, h.count<SignInEvent.NotSupported>())
        assertEquals(SignInOutcome.Success, h.outcome)
    }
}
