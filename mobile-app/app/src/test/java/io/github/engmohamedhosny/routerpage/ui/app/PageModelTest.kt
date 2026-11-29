package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.discovery.CertSummary
import io.github.engmohamedhosny.routerpage.discovery.TlsSummary
import io.github.engmohamedhosny.routerpage.session.SharedPin
import io.github.engmohamedhosny.routerpage.session.WipeScope
import io.github.engmohamedhosny.routerpage.session.wipeAfterLeaving
import io.github.engmohamedhosny.routerpage.session.wipeBeforeOpening
import io.github.engmohamedhosny.routerpage.signin.PinControl
import io.github.engmohamedhosny.routerpage.signin.SavedRouter
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.signin.SignInOutcome
import io.github.engmohamedhosny.routerpage.signin.SignInReason
import io.github.engmohamedhosny.routerpage.signin.TrustBinding
import io.github.engmohamedhosny.routerpage.ui.components.PageSecurity
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingStep
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.ui.screens.loading.StepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageModelTest {

    @Test
    fun `typed text becomes an http URL, and only router addresses pass`() {
        assertEquals("http://192.168.1.1", Addresses.toUrl(" 192.168.1.1 "))
        assertEquals("https://192.168.1.1:8443/x", Addresses.toUrl("https://192.168.1.1:8443/x"))
        assertEquals("http://router.home:8080", Addresses.toUrl("router.home:8080"))
        for (bad in listOf("", "  ", "my router", "ftp://192.168.1.1", "file:///etc/hosts", "user@192.168.1.1")) {
            assertNull(bad, Addresses.toUrl(bad))
        }
    }

    @Test
    fun `a saved router opens where it was bound`() {
        val router = SavedRouter("r1", "Home", "192.168.1.250")
        assertEquals("http://192.168.1.250", Addresses.savedUrl(router))
        val bound = router.copy(binding = TrustBinding("192.168.1.250", "https", 443))
        assertEquals("https://192.168.1.250", Addresses.savedUrl(bound))
        assertEquals("https://r.lan", Addresses.savedUrl(router.copy(address = "https://r.lan")))
    }

    @Test
    fun `the pill shows the host and only an unusual port`() {
        assertEquals("192.168.1.1", Addresses.display("https://192.168.1.1/html/index.asp?x=1"))
        assertEquals("192.168.1.1", Addresses.display("http://192.168.1.1:80/"))
        assertEquals("10.0.2.2:18443", Addresses.display("https://10.0.2.2:18443/"))
    }

    @Test
    fun `suggestions are only recent addresses and found routers, each once`() {
        val chips = Addresses.chips(
            recents = listOf("192.168.1.250", "192.168.1.1", "10.9.9.9"),
            found = listOf("192.168.1.1", "192.168.1.3", "192.168.1.3"),
        )
        // the last two opened, what was found, then older ones while there is room
        assertEquals(listOf("192.168.1.250", "192.168.1.1", "192.168.1.3", "10.9.9.9"), chips.map { it.ip })
        assertEquals(listOf(true, true, false, true), chips.map { it.openedBefore })
    }

    @Test
    fun `at most five suggestions, and none made up`() {
        val found = (1..6).map { "192.168.1.$it" }
        val chips = Addresses.chips(listOf("10.0.0.1", "10.0.0.2", "10.0.0.3"), found)
        assertEquals(listOf("10.0.0.1", "10.0.0.2", "192.168.1.1", "192.168.1.2", "192.168.1.3"), chips.map { it.ip })
        assertEquals(Addresses.MAX_CHIPS, chips.size)
        assertTrue(Addresses.chips(emptyList(), emptyList()).isEmpty())
        assertEquals(listOf("10.0.0.9"), Addresses.chips(emptyList(), listOf("10.0.0.9")).map { it.ip })
        assertEquals(listOf("10.0.0.9"), Addresses.chips(listOf("10.0.0.9"), listOf("10.0.0.9")).map { it.ip })
    }

    @Test
    fun `the address bar holds what Go would open again`() {
        assertEquals("192.168.1.1", Addresses.editText("http://192.168.1.1/"))
        assertEquals("192.168.1.1/html/index.asp?x=1", Addresses.editText("http://192.168.1.1/html/index.asp?x=1"))
        assertEquals("https://192.168.1.250/", Addresses.editText("https://192.168.1.250/"))
        for (url in listOf("http://192.168.1.1/", "https://192.168.1.250:8443/a")) {
            val typed = Addresses.toUrl(Addresses.editText(url))!!
            assertEquals(url.removeSuffix("/"), typed.removeSuffix("/"))
        }
    }

    @Test
    fun `Go submits a changed address, reloads an unchanged one and keeps a bad one`() {
        val shown = AddressEdit("192.168.1.1")
        assertEquals("192.168.1.1", shown.text)
        assertEquals(AddressGo.Reload, addressGo(shown))
        assertEquals(AddressGo.Open("192.168.1.250"), addressGo(shown.copy(text = " 192.168.1.250 ")))
        assertEquals(AddressGo.Close, addressGo(shown.copy(text = "  ")))
        assertEquals(AddressGo.Close, addressGo(AddressEdit("")))
        // the scope rules are the start page field's: only router addresses
        for (bad in listOf("my router", "ftp://192.168.1.1", "user@192.168.1.1")) {
            assertEquals(bad, AddressGo.Invalid, addressGo(shown.copy(text = bad)))
        }
    }

    @Test
    fun `recents are newest first without repeats`() {
        val recents = Addresses.recorded(listOf("a", "b"), "b")
        assertEquals(listOf("b", "a"), recents)
        assertEquals(Addresses.MAX_RECENTS, (1..20).fold(emptyList<String>()) { list, i -> Addresses.recorded(list, "$i") }.size)
    }

    @Test
    fun `the TLS badge and the legacy note`() {
        assertEquals("1.0", shortTlsVersion("TLS 1.0"))
        assertEquals("1.1", shortTlsVersion("TLSv1.1"))
        assertNull(shortTlsVersion("unknown"))
        assertNull(shortTlsVersion(null))
        assertTrue(isLegacyTls("1.1"))
        assertFalse(isLegacyTls("1.2"))
        assertEquals(PageSecurity.Http, securityFor("http://192.168.1.1", "1.0"))
        assertEquals(PageSecurity.Tls("1.0"), securityFor("https://192.168.1.1", "1.0"))
        assertEquals(PageSecurity.Tls(UNKNOWN_TLS), securityFor("https://192.168.1.1", null))
    }

    private fun statuses(facts: LoadingFacts) = loadingSteps(facts).map { it.javaClass.simpleName to it.status }

    @Test
    fun `the checklist holds only the steps this open has`() {
        assertEquals(
            listOf("Find" to StepStatus.Current, "Page" to StepStatus.Pending),
            statuses(LoadingFacts("192.168.1.1")),
        )
        val saved = LoadingFacts("192.168.1.1", https = true, signInUser = "admin", signInPhase = SignInPhase.Waiting)
        assertEquals(
            listOf(
                "Find" to StepStatus.Current,
                "Security" to StepStatus.Pending,
                "SignIn" to StepStatus.Pending,
                "Page" to StepStatus.Pending,
            ),
            statuses(saved),
        )
        val agreed = saved.copy(pageStarted = true, tlsVersion = "1.0", signInPhase = SignInPhase.InProgress)
        assertEquals(
            listOf(
                "Find" to StepStatus.Done,
                "Security" to StepStatus.Done,
                "SignIn" to StepStatus.Current,
                "Page" to StepStatus.Pending,
            ),
            statuses(agreed),
        )
        assertEquals(LoadingStep.Security("1.0", StepStatus.Done), loadingSteps(agreed)[1])
        assertEquals(StepStatus.Current, loadingSteps(agreed.copy(signInPhase = SignInPhase.Done)).last().status)
    }

    @Test
    fun `sign-in events become the boards' toasts`() {
        assertEquals(RouterToast.SignedIn("admin"), toastFor(SignInEvent.SignedInAutomatically("admin")))
        assertEquals(RouterToast.AutoSignInNotSupported, toastFor(SignInEvent.NotSupported))
        assertEquals(
            RouterToast.WrongPassword,
            toastFor(SignInEvent.Finished(SignInOutcome.Failed(SignInReason.WRONG_PASSWORD))),
        )
        val loadError = toastFor(SignInEvent.Finished(SignInOutcome.Failed(SignInReason.LOAD_ERROR)))
        assertEquals(RouterToast.Message("Saved sign-in failed — sign in manually", warn = true), loadError)
        assertNull(toastFor(SignInEvent.SigningIn("admin")))
        assertNull(toastFor(SignInEvent.Finished(SignInOutcome.Success)))
        assertNull(toastFor(SignInEvent.Finished(SignInOutcome.Declined)))
        assertNull(toastFor(SignInEvent.Finished(SignInOutcome.Skipped(SignInReason.CANCELLED))))
        assertNull(toastFor(SignInEvent.Finished(SignInOutcome.Skipped(SignInReason.BUSY))))
        assertEquals(
            RouterToast.Message("Not signed in — sign in manually", warn = true),
            toastFor(SignInEvent.Finished(SignInOutcome.Skipped(SignInReason.PAGE_DOM))),
        )
    }

    @Test
    fun `a saved router stays covered until the sign-in outcome is final`() {
        // no saved sign-in: the first finished page is shown
        assertTrue(mayReveal(SignInPhase.None, pageFinished = true))
        assertFalse(mayReveal(SignInPhase.None, pageFinished = false))
        // the login page has loaded, and the engine is still looking at it or filling it
        assertFalse(mayReveal(SignInPhase.Waiting, pageFinished = true))
        assertFalse(mayReveal(SignInPhase.InProgress, pageFinished = true))
        assertFalse(mayReveal(SignInPhase.InProgress, pageFinished = true, searchOver = true))
        // it gave up looking without a word, e.g. already signed in
        assertTrue(mayReveal(SignInPhase.Waiting, pageFinished = true, searchOver = true))
        assertFalse(mayReveal(SignInPhase.Waiting, pageFinished = false, searchOver = true))
        // a final outcome
        assertTrue(mayReveal(SignInPhase.Done, pageFinished = true))
        assertFalse(mayReveal(SignInPhase.Done, pageFinished = false))
        // the safety timeout, except under a question
        assertTrue(mayReveal(SignInPhase.Waiting, pageFinished = false, timedOut = true))
        assertTrue(mayReveal(SignInPhase.InProgress, pageFinished = false, timedOut = true))
        assertFalse(mayReveal(SignInPhase.Asking, pageFinished = true, timedOut = true))
    }

    @Test
    fun `the top bar hides on the way down and returns on the way up`() {
        val policy = ScrollBarPolicy(thresholdPx = 50, settleMillis = 300)
        assertTrue(policy.onScroll(30, 0, 1_000))
        assertFalse(policy.onScroll(200, 30, 1_010))
        // the resize that hiding causes is ignored
        assertFalse(policy.onScroll(0, 200, 1_100))
        assertFalse(policy.onScroll(180, 200, 2_000))
        assertTrue(policy.onScroll(100, 180, 2_010))
        assertTrue(policy.onScroll(0, 100, 2_020))
    }

    @Test
    fun `zoom steps by a quarter within its limits`() {
        assertEquals(125, Zoom.step(100, up = true).first)
        assertEquals(1.25f, Zoom.step(100, up = true).second, 0.001f)
        assertEquals(Zoom.MIN to 1f, Zoom.step(Zoom.MIN, up = false))
        assertEquals(Zoom.MAX to 1f, Zoom.step(Zoom.MAX, up = true))
        // a pinch can go past the ends: "+" there never zooms out
        assertEquals(400 to 1f, Zoom.step(400, up = true))
        assertEquals(375, Zoom.step(400, up = false).first)
        assertEquals(30 to 1f, Zoom.step(30, up = false))
    }

    @Test
    fun `the zoom number follows the user, not the layout`() {
        val zoom = ZoomTracker()
        // the first layout settles on its overview scale
        assertEquals(100, zoom.onScale(2.625f, 1.1f, 1080))
        zoom.userActed(1080)
        assertEquals(150, zoom.onScale(1.1f, 1.65f, 1080))
        // rotated: the page is scaled to the new width
        assertEquals(150, zoom.onScale(1.65f, 3.4f, 2200))
        assertEquals(125, zoom.onScale(1.8f, 1.5f, 2200))
        zoom.reset()
        assertEquals(100, zoom.onScale(1.5f, 1.1f, 2200))
    }

    @Test
    fun `one open router wipes everything, more keep each other signed in`() {
        val home = TabTarget("http://192.168.1.1", "r1")
        val other = TabTarget("http://192.168.1.250", "r2")
        assertEquals(WipeScope.Everything, wipeBeforeOpening(home, emptyList()))
        assertEquals(WipeScope.Host, wipeBeforeOpening(home, listOf(other)))
        // the same router in a second tab shares its session
        assertEquals(WipeScope.Nothing, wipeBeforeOpening(home, listOf(other, home)))
        // another saved router, or a typed address, at the same IP must not get its cookies
        assertEquals(WipeScope.Host, wipeBeforeOpening(home.copy(routerId = "r3"), listOf(home)))
        assertEquals(WipeScope.Host, wipeBeforeOpening(home.copy(routerId = null), listOf(home)))

        assertEquals(WipeScope.Everything, wipeAfterLeaving(home, emptyList()))
        assertEquals(WipeScope.Host, wipeAfterLeaving(home, listOf(other)))
        assertEquals(WipeScope.Nothing, wipeAfterLeaving(home, listOf(other, home.copy(url = "https://192.168.1.1/x"))))
    }

    @Test
    fun `the certificate pin stays until the last sign-in is done`() {
        val calls = ArrayList<String>()
        val pin = SharedPin(object : PinControl {
            override fun arm(ip: String, port: Int, certSha256: ByteArray) {
                calls += "arm $ip:$port"
            }

            override fun disarm(ip: String, port: Int) {
                calls += "disarm $ip:$port"
            }
        })
        pin.arm("192.168.1.1", 443, ByteArray(32))
        pin.arm("192.168.1.1", 443, ByteArray(32))
        pin.disarm("192.168.1.1", 443)
        assertEquals(2, calls.size)
        pin.disarm("192.168.1.1", 443)
        assertEquals("disarm 192.168.1.1:443", calls.last())
    }

    private val routers = listOf(
        SavedRouter("r1", "Home router", "192.168.1.250", user = "admin", passwordRef = "r1"),
        SavedRouter("r2", "Upstairs AP", "192.168.1.3"),
    )

    @Test
    fun `the router cards follow the search and the statuses`() {
        val cards = routerCards(routers, "", mapOf("r1" to RouterStatus.Online)) { RouterImage.Black3e }
        assertEquals(listOf(RouterStatus.Online, RouterStatus.Checking), cards.map { it.status })
        assertEquals(listOf("admin", null), cards.map { it.signInUser })
        assertEquals(listOf("r2"), routerCards(routers, "upst", emptyMap()) { RouterImage.White2c }.map { it.id })
        assertEquals(listOf("r1"), routerCards(routers, "1.250", emptyMap()) { RouterImage.White2c }.map { it.id })
        assertEquals(listOf("r1"), savedSignIns(routers) { RouterImage.White2c }.map { it.id })
    }

    @Test
    fun `copied diagnostics name no address or certificate`() {
        val info = DiagnosticsInfo(
            https = true,
            tls = TlsSummary(
                version = "TLS 1.0",
                cipherSuite = "TLS_RSA_WITH_AES_256_CBC_SHA",
                secureRenegotiation = false,
                cert = CertSummary("CN=router-A1B2", "CN=router-A1B2", 0, 1, "ab", true, false, true),
            ),
            signInOutcome = "success",
            networkName = "wlan0",
            gateway = "192.168.1.1",
            vpn = false,
            webViewVersion = "134.0.1",
        )
        val rows = diagnosticsRows(info).associate { it.label to it.value }
        assertEquals("TLS 1.0", rows["TLS version"])
        assertEquals("RSA_WITH_AES_256_CBC_SHA", rows["Cipher"])
        assertEquals("Expired, self-signed", rows["Certificate"])
        assertEquals("192.168.1.1", rows["Gateway"])

        val copied = sanitizedDiagnostics(info, "0.0.1", "16")
        assertTrue(copied, "TLS 1.0" in copied && "134.0.1" in copied)
        assertFalse(copied, "192.168" in copied || "router-A1B2" in copied)
        assertEquals("None (plain HTTP)", diagnosticsRows(info.copy(https = false)).first().value)
    }

    @Test
    fun `file sizes`() {
        assertEquals("Unknown size", fileSize(-1))
        assertEquals("900 B", fileSize(900))
        assertEquals("48 KB", fileSize(48 * 1024))
        assertEquals("1.5 MB", fileSize(1_572_864))
    }

    @Test
    fun `open https keeps the host and path and drops the port`() {
        assertEquals("https://192.168.1.1", Addresses.httpsUrl("http://192.168.1.1"))
        assertEquals("https://192.168.1.1/a/b.html?x=1#c", Addresses.httpsUrl("http://192.168.1.1:8080/a/b.html?x=1#c"))
        assertEquals("https://router.lan/", Addresses.httpsUrl("HTTP://router.lan:80/"))
        assertEquals("https://[fe80::1]/", Addresses.httpsUrl("http://[fe80::1]:8080/"))
        assertNull(Addresses.httpsUrl("https://192.168.1.1"))
        assertNull(Addresses.httpsUrl("routerpage://routers"))
    }
}
