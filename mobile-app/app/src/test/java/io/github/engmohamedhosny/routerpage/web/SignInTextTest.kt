package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.signin.ConfirmReason
import io.github.engmohamedhosny.routerpage.signin.ConfirmRequest
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.signin.SignInOutcome
import io.github.engmohamedhosny.routerpage.signin.SignInReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInTextTest {

    private fun request(reason: ConfirmReason, unencrypted: Boolean = false) =
        ConfirmRequest("r1", "Home", "192.168.1.1", "admin", reason, path = null, unencrypted = unencrypted)

    @Test
    fun onlyACertificateOrNetworkChangeOffersToUpdate() {
        for (reason in ConfirmReason.entries) {
            assertEquals(
                reason == ConfirmReason.CERT_CHANGED || reason == ConfirmReason.NETWORK_CHANGED,
                SignInText.confirm(request(reason)).offerUpdate,
            )
        }
    }

    @Test
    fun plainHttpSaysSo() {
        assertTrue("without encryption" in SignInText.confirm(request(ConfirmReason.ASK, unencrypted = true)).body)
        assertTrue("without encryption" !in SignInText.confirm(request(ConfirmReason.ASK)).body)
    }

    @Test
    fun outcomeEventsHaveTheDesktopWording() {
        fun finished(outcome: SignInOutcome) = SignInText.message(SignInEvent.Finished(outcome))
        assertEquals("Saved sign-in failed — sign in manually", finished(SignInOutcome.Failed(SignInReason.REJECTED)))
        assertEquals("Couldn't confirm sign-in — check the page", finished(SignInOutcome.Uncertain(SignInReason.NO_VERDICT)))
        assertNull(finished(SignInOutcome.Declined))
        assertNull(finished(SignInOutcome.Skipped(SignInReason.CANCELLED)))
        assertNull(finished(SignInOutcome.Success))
        assertEquals("Signed in as admin automatically", SignInText.message(SignInEvent.SignedInAutomatically("admin")))
        assertEquals("Signed in automatically", SignInText.message(SignInEvent.SignedInAutomatically("")))
    }

    @Test
    fun theLogWordCarriesNoDetail() {
        assertEquals("failed", SignInText.word(SignInOutcome.Failed(SignInReason.WRONG_PASSWORD)))
        assertEquals("success", SignInText.word(SignInOutcome.Success))
        assertEquals("skipped", SignInText.word(SignInOutcome.Skipped(SignInReason.NO_READY)))
    }
}
