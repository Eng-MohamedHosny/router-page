package io.github.engmohamedhosny.routerpage.signin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {

    private val https = Origin("https", HOST, 443)
    private val http = Origin("http", HOST, 80)
    private val secure = TrustBinding(HOST, "https", 443, "aa")
    private val plain = TrustBinding(HOST, "http", 80)
    private val accessPoint = BssidBinding.create("12:34:56:78:9a:bc")!!

    private fun facts(
        target: Origin = https,
        binding: TrustBinding? = secure,
        cert: String? = if (target.https) "aa" else null,
        bssidBinding: BssidBinding? = null,
        bssid: String? = null,
        pageChanged: Boolean = false,
        generic: Boolean = false,
        askBefore: Boolean = false,
        failed: Boolean = false,
    ) = SignInFacts(binding, target, cert, bssidBinding, bssid, pageChanged, generic, askBefore, failed)

    private fun confirm(vararg reasons: ConfirmReason) = Decision.Confirm(reasons.toList())

    @Test
    fun https() {
        assertEquals(Decision.Go, SignInPolicy.decide(facts()))
        assertEquals(Decision.Go, SignInPolicy.decide(facts(binding = null)))
        assertEquals(Decision.Skip(SignInReason.CERTIFICATE_UNKNOWN), SignInPolicy.decide(facts(cert = null)))
        assertEquals(confirm(ConfirmReason.CERT_CHANGED), SignInPolicy.decide(facts(cert = "bb")))
        assertEquals(confirm(ConfirmReason.ASK), SignInPolicy.decide(facts(askBefore = true)))
        assertEquals(confirm(ConfirmReason.ASK), SignInPolicy.decide(facts(failed = true)))
        assertEquals(confirm(ConfirmReason.ASK), SignInPolicy.decide(facts(binding = secure.copy(host = "10.0.0.1"))))
        assertEquals(confirm(ConfirmReason.PAGE_CHANGED), SignInPolicy.decide(facts(pageChanged = true, failed = true)))
        assertEquals(
            confirm(ConfirmReason.CERT_CHANGED, ConfirmReason.GENERIC_FORM_CHANGED),
            SignInPolicy.decide(facts(cert = "bb", pageChanged = true, generic = true)),
        )
    }

    @Test
    fun aBoundSchemeOrPortIsNeverLeft() {
        val skip = Decision.Skip(SignInReason.ADDRESS_CHANGED)
        assertEquals(skip, SignInPolicy.decide(facts(target = http)))
        assertEquals(skip, SignInPolicy.decide(facts(target = https.copy(port = 8443))))
        assertEquals(skip, SignInPolicy.decide(facts(target = https, binding = plain)))
        // a damaged stored binding matches nothing
        assertEquals(skip, SignInPolicy.decide(facts(binding = TrustBinding("", "", 0))))
    }

    @Test
    fun plainHttp() {
        val ask = confirm(ConfirmReason.ASK)
        assertEquals(ask, SignInPolicy.decide(facts(target = http, binding = null)))
        assertEquals(ask, SignInPolicy.decide(facts(target = http, binding = plain)))
        val bound = facts(target = http, binding = plain, bssidBinding = accessPoint, bssid = "12:34:56:78:9A:BC")
        assertEquals(Decision.Go, SignInPolicy.decide(bound))
        assertEquals(ask, SignInPolicy.decide(bound.copy(lastSignInFailed = true)))
        assertEquals(ask, SignInPolicy.decide(bound.copy(askBeforeSavedSignIn = true)))
        assertEquals(ask, SignInPolicy.decide(bound.copy(binding = plain.copy(host = "10.0.0.1"))))
        assertEquals(confirm(ConfirmReason.PAGE_CHANGED), SignInPolicy.decide(bound.copy(pageChanged = true)))
        assertEquals(confirm(ConfirmReason.NETWORK_CHANGED), SignInPolicy.decide(bound.copy(bssid = "12:34:56:78:9a:bd")))
        assertEquals(confirm(ConfirmReason.NETWORK_CHANGED), SignInPolicy.decide(bound.copy(bssid = null)))
    }

    @Test
    fun whatIsStoredAfterSuccess() {
        assertEquals(secure, SignInPolicy.bindingAfterSuccess(facts(binding = null), null))
        assertEquals(plain, SignInPolicy.bindingAfterSuccess(facts(target = http, binding = null), ConfirmAnswer.ALLOW))
        assertNull(SignInPolicy.bindingAfterSuccess(facts(), null))
        assertNull(SignInPolicy.bindingAfterSuccess(facts(cert = "bb"), ConfirmAnswer.ALLOW))
        assertEquals("bb", SignInPolicy.bindingAfterSuccess(facts(cert = "bb"), ConfirmAnswer.ALLOW_AND_UPDATE)!!.certSha256)
        // the certificate is the identity: it may move
        val moved = facts(binding = secure.copy(host = "10.0.0.1"))
        assertEquals(HOST, SignInPolicy.bindingAfterSuccess(moved, ConfirmAnswer.ALLOW)!!.host)

        assertTrue(SignInPolicy.mayRememberPage(facts(), null))
        assertFalse(SignInPolicy.mayRememberPage(facts(cert = "bb"), ConfirmAnswer.ALLOW))
        assertTrue(SignInPolicy.mayRememberPage(facts(cert = "bb"), ConfirmAnswer.ALLOW_AND_UPDATE))
    }

    @Test
    fun onlyASaltedHashOfAReadableAccessPointIsKept() {
        assertNotNull(accessPoint)
        assertTrue(accessPoint.matches(" 12:34:56:78:9A:BC "))
        assertFalse(accessPoint.hash.contains("12:34"))
        assertNotEquals(accessPoint.hash, BssidBinding.create("12:34:56:78:9a:bc")!!.hash)
        assertNull(BssidBinding.create("02:00:00:00:00:00"))
        assertNull(BssidBinding.create("00:00:00:00:00:00"))
        assertNull(BssidBinding.create("<unknown ssid>"))
        assertNull(BssidBinding.create(null))
        assertFalse(accessPoint.matches(null))
    }

    @Test
    fun originsAndAddresses() {
        assertEquals("http://192.168.1.1", Origin.of("HTTP://192.168.1.1:80/a?b#c").toString())
        assertEquals("https://router.home:8443", Origin.of("https://user:pw@Router.Home.:8443/").toString())
        assertEquals("http://[fd00::1]", Origin.of("http://[FD00::1]/").toString())
        assertNull(Origin.of("about:blank"))
        assertNull(Origin.of("file:///x"))
        assertNull(Origin.of(null))

        val address = RouterAddress.parse(" 192.168.1.250 ")!!
        assertEquals(setOf("http://192.168.1.250", "https://192.168.1.250"), address.helperOrigins())
        assertEquals(
            setOf("http://192.168.1.1:8080", "https://192.168.1.1:8080"),
            RouterAddress.parse("http://192.168.1.1:8080/login")!!.helperOrigins(),
        )
        assertTrue(address.isHost("192.168.1.250"))
        assertTrue(address.isHost("192.168.1.250:443"))
        assertFalse(address.isHost("192.168.1.2"))
        assertNull(RouterAddress.parse("a b"))
        assertNull(RouterAddress.parse("admin@192.168.1.1"))
        assertNull(RouterAddress.parse("ftp://x"))

        val store = UpstreamCertStore()
        store.record("Router.Home.", "10.0.0.1", 443, ByteArray(32))
        assertEquals("10.0.0.1", store.lookup("router.home", 443)!!.ip)
        assertNull(store.lookup("router.home", 8443))
        store.record("router.home", "10.0.0.1", 443, null)
        assertNull(store.lookup("router.home", 443))
    }

    @Test
    fun genericFingerprintsIgnoreSessionPartsAndSpacing() {
        val field = FieldAttrs("pw", "pw", "Password", "OFF")
        fun form(path: String, text: String) = FormDescription(path, "/cgi;sid=1?x=2", null, field, 1, SubmitButton("go", text))

        assertEquals(
            GenericForm.fingerprint(form("/a;jsessionid=1/login?t=1", "Log  In ")),
            GenericForm.fingerprint(form("/a//login#top", "log in")),
        )
        assertNotEquals(GenericForm.fingerprint(form("/a", "log in")), GenericForm.fingerprint(form("/b", "log in")))
        assertEquals(FormProbe.NotFound, GenericForm.readProbe(Json.parse("""{"verdict":"ok","chain":"0"}""")))
        assertNull(GenericForm.readLook("nonsense"))
    }
}
