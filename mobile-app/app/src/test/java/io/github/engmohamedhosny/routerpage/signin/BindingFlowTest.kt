package io.github.engmohamedhosny.routerpage.signin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trust-on-first-use rules through the whole orchestrator. */
class BindingFlowTest {

    private val home = "aa:bb:cc:dd:ee:01"
    private val cafe = "aa:bb:cc:dd:ee:02"

    /** One open that succeeds if allowed to send. */
    private fun open(h: Harness): SignInOrchestrator {
        h.events.clear()
        h.questions.clear()
        h.page.probes["huawei-hg531"] = { "\"ok\"" }
        val signIn = h.open()
        h.page.onSubmit = { h.navigate(signIn, "${h.page.origin}/html/content.html") }
        h.load(signIn)
        h.clock.run()
        return signIn
    }

    private fun reasons(h: Harness) = h.questions.map { it.request.reason }

    @Test
    fun theSameCertificateSignsInSilently() {
        val h = Harness()
        open(h)
        open(h)

        assertTrue(h.questions.isEmpty())
        assertEquals(SignInOutcome.Success, h.outcome)
    }

    @Test
    fun anotherCertificateAsksAndAllowOnceKeepsTheOldBinding() {
        val h = Harness()
        open(h)
        val first = h.router
        h.certs.record(HOST, HOST, 443, Harness.OTHER_CERT)

        h.answer = { ConfirmAnswer.DENY }
        h.pin.log.clear()
        open(h)
        assertEquals(listOf(ConfirmReason.CERT_CHANGED), reasons(h))
        assertEquals(SignInOutcome.Declined, h.outcome)
        assertTrue(h.pin.log.isEmpty())

        h.answer = { ConfirmAnswer.ALLOW }
        h.page.pageMark = { """{"title":"Other","boxes":[]}""" }
        open(h)
        assertEquals(listOf(ConfirmReason.CERT_CHANGED, ConfirmReason.PAGE_CHANGED), reasons(h))
        assertEquals(SignInOutcome.Success, h.outcome)
        assertEquals("arm $HOST:443 0202", h.pin.log.first())
        assertEquals(first.binding, h.router.binding)
        assertEquals(first.pageFingerprint, h.router.pageFingerprint)

        h.answer = { ConfirmAnswer.ALLOW_AND_UPDATE }
        open(h)
        assertEquals(Harness.OTHER_CERT.toHex(), h.router.binding!!.certSha256)
        open(h)
        assertTrue(h.questions.isEmpty())
    }

    @Test
    fun aCertificateThatChangesWhileAskingStopsEverything() {
        val h = Harness()
        h.askBefore = true
        h.answer = {
            h.certs.record(HOST, HOST, 443, Harness.OTHER_CERT)
            ConfirmAnswer.ALLOW
        }
        open(h)

        assertEquals(SignInOutcome.Skipped(SignInReason.CERTIFICATE_CHANGED_AGAIN), h.outcome)
        assertTrue(h.page.payloads.isEmpty())
        assertTrue(h.pin.log.isEmpty())
    }

    @Test
    fun httpsWithoutAKnownCertificateFailsClosed() {
        val h = Harness()
        h.certs.clear()
        open(h)

        assertEquals(SignInOutcome.Skipped(SignInReason.CERTIFICATE_UNKNOWN), h.outcome)
        assertTrue(h.page.payloads.isEmpty())
    }

    @Test
    fun anHttpsRouterAskingOverHttpIsNeverAnswered() {
        val h = Harness()
        open(h)
        h.page.origin = HTTP
        open(h)

        assertEquals(SignInOutcome.Skipped(SignInReason.ADDRESS_CHANGED), h.outcome)
        assertTrue(h.questions.isEmpty())
        assertEquals(1, h.page.payloads.size)
    }

    @Test
    fun plainHttpAsksOnEveryOpen() {
        val h = Harness()
        h.page.origin = HTTP
        repeat(3) {
            open(h)
            assertEquals(listOf(ConfirmReason.ASK), reasons(h))
            assertTrue(h.questions.single().request.unencrypted)
            assertEquals(SignInOutcome.Success, h.outcome)
        }
        assertTrue(h.router.unencrypted)
        // no certificate: nothing to pin
        assertTrue(h.pin.log.isEmpty())
    }

    @Test
    fun theAccessPointBindingAllowsSilentSignInOnThatAccessPointOnly() {
        val h = Harness()
        h.page.origin = HTTP
        h.bssid = home
        assertTrue(h.routers.setBssid(h.id, home))

        open(h)
        assertTrue(h.questions.isEmpty())
        assertEquals(SignInOutcome.Success, h.outcome)

        h.bssid = cafe
        h.answer = { ConfirmAnswer.DENY }
        open(h)
        assertEquals(listOf(ConfirmReason.NETWORK_CHANGED), reasons(h))

        h.bssid = null
        open(h)
        assertEquals(listOf(ConfirmReason.NETWORK_CHANGED), reasons(h))

        h.bssid = cafe
        h.answer = { ConfirmAnswer.ALLOW_AND_UPDATE }
        open(h)
        open(h)
        assertTrue(h.questions.isEmpty())
    }

    @Test
    fun anAccessPointThatChangesWhileAskingStopsEverything() {
        val h = Harness()
        h.page.origin = HTTP
        h.bssid = cafe
        h.routers.setBssid(h.id, home)
        h.answer = {
            h.bssid = home
            ConfirmAnswer.ALLOW
        }
        open(h)

        assertEquals(SignInOutcome.Skipped(SignInReason.ROUTER_CHANGED), h.outcome)
        assertTrue(h.page.payloads.isEmpty())
    }

    @Test
    fun aChangedLoginPageAsksEvenWithTheSameCertificate() {
        val h = Harness()
        open(h)
        val old = h.router.pageFingerprint
        h.page.pageMark = { """{"title":"Something else","boxes":["pw|"]}""" }
        open(h)

        assertEquals(listOf(ConfirmReason.PAGE_CHANGED), reasons(h))
        assertTrue(old != h.router.pageFingerprint)
    }

    @Test
    fun aNewPasswordStartsTrustOver() {
        val h = Harness()
        open(h)
        h.routers.update(h.id, "Home", HOST, "admin", "another".toCharArray())
        assertNull(h.router.binding)
        assertNull(h.router.pageFingerprint)
        h.certs.record(HOST, HOST, 443, Harness.OTHER_CERT)
        open(h)

        assertTrue(h.questions.isEmpty())
        assertEquals(Harness.OTHER_CERT.toHex(), h.router.binding!!.certSha256)
    }
}
