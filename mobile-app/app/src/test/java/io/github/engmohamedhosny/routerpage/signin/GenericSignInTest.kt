package io.github.engmohamedhosny.routerpage.signin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericSignInTest {

    private val box = """{"name":"pw","id":"pw","placeholder":"","autocomplete":""}"""

    private fun probe(action: String = "/login.cgi") =
        """{"verdict":"ok","chain":"0","form":{"framePath":"/","action":"$action",""" +
            """"username":{"name":"user","id":"","placeholder":"","autocomplete":""},"password":$box,""" +
            """"visibleInputs":2,"submit":{"id":"go","text":"Log in"}}}"""

    private fun look(doc: Int = 1, elements: Int = 20, error: String? = null, password: Boolean = true) =
        """{"loading":false,"docs":{"0":$doc.5},"elements":$elements,""" +
            """"errors":[${if (error == null) "" else """{"at":"0","text":"$error"}"""}],""" +
            """"passwords":[${if (password) box else ""}]}"""

    /** [after] is what the page shows once the credential was sent. */
    private fun run(h: Harness, after: String, action: String = "/login.cgi"): SignInOrchestrator {
        h.events.clear()
        h.questions.clear()
        var submitted = false
        h.page.probes["generic-form"] = { probe(action) }
        h.page.look = { if (submitted) after else look() }
        h.page.onSubmit = { submitted = true }
        val signIn = h.open()
        h.load(signIn)
        h.clock.run()
        return signIn
    }

    @Test
    fun theSameFormMustBeSeenTwiceAboutThreeHundredMsApart() {
        val h = Harness()
        run(h, look(doc = 2, elements = 80, password = false))

        assertTrue(h.eventTimes.first() in 300L..450L)
        assertEquals(SignInOutcome.Success, h.outcome)
        assertNotNull(h.router.pageFingerprint)
        h.assertPinReleased()
    }

    @Test
    fun thePayloadCarriesTheProbedFormAsExpected() {
        val h = Harness()
        run(h, look(doc = 2, elements = 80, password = false))

        val payload = Json.parse(h.page.payloads.single()) as Map<*, *>
        assertEquals("generic-form", payload["modelId"])
        assertEquals(
            """{"action":"/login.cgi","framePath":"/",""" +
                """"password":{"autocomplete":"","id":"pw","name":"pw","placeholder":""},""" +
                """"submit":{"id":"go","text":"Log in"},""" +
                """"username":{"autocomplete":"","id":"","name":"user","placeholder":""},"visibleInputs":2}""",
            payload["expected"],
        )
    }

    @Test
    fun theGenericModelNeedsNoUserName() {
        val h = Harness(user = "")
        run(h, look(doc = 2, elements = 80, password = false))

        assertEquals(SignInOutcome.Success, h.outcome)
    }

    @Test
    fun newErrorTextBesideTheBoxIsAFailure() {
        val h = Harness()
        run(h, look(error = "Invalid password"))

        assertEquals(SignInOutcome.Failed(SignInReason.REJECTED), h.outcome)
        assertTrue(h.router.lastSignInFailed)
        h.assertPinReleased()
    }

    @Test
    fun theBoxBackAfterAReloadOrNeverLeavingIsAFailure() {
        val reload = Harness()
        run(reload, look(doc = 2))
        assertEquals(SignInOutcome.Failed(SignInReason.REJECTED), reload.outcome)
        assertTrue(reload.clock.now < 3000)

        val stays = Harness()
        run(stays, look())
        assertEquals(SignInOutcome.Failed(SignInReason.REJECTED), stays.outcome)
        assertTrue(stays.clock.now in 8000L..9000L)
    }

    @Test
    fun neitherSuccessNorFailureIsUncertainAndRemembersNothing() {
        for (after in listOf(look(password = false), look(doc = 2, elements = 3, error = "Error", password = false))) {
            val h = Harness()
            run(h, after)

            assertEquals(SignInOutcome.Uncertain(SignInReason.NO_VERDICT), h.outcome)
            assertNull(h.router.pageFingerprint)
            assertNull(h.router.binding)
            assertTrue(h.router.lastSignInFailed)
            assertEquals(0, h.count<SignInEvent.SignedInAutomatically>())
            h.assertPinReleased()
        }
    }

    @Test
    fun aChangedFormAsksFirstAndNamesItsPage() {
        val h = Harness()
        run(h, look(doc = 2, elements = 80, password = false))
        h.answer = { ConfirmAnswer.DENY }
        run(h, look(), action = "/other.cgi")

        val question = h.questions.single().request
        assertEquals(ConfirmReason.GENERIC_FORM_CHANGED, question.reason)
        assertEquals("/", question.path)
        assertEquals(1, h.page.payloads.size)
    }

    @Test
    fun anUnreadablePageIsNotFilled() {
        val h = Harness()
        h.page.probes["generic-form"] = { probe() }
        h.load(h.open())
        h.clock.run()

        assertEquals(SignInOutcome.Skipped(SignInReason.PAGE_UNREADABLE), h.outcome)
        assertTrue(h.page.payloads.isEmpty())
        assertFalse(h.router.lastSignInFailed)
        h.assertPinReleased()
    }
}
