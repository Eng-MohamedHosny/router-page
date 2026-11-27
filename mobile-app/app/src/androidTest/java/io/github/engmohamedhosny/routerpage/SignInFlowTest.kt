package io.github.engmohamedhosny.routerpage

import android.util.Base64
import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.BASIC
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.BASIC_BAD
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.BASIC_PLAIN
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.HG531
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.PLAIN
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.ZYXEL
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.attempts
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Auto sign-in end to end: the real WebView, proxy, credential channel and Keystore vault against
 * the JVM mock routers. No test talks to a real router.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class SignInFlowTest {

    private val harness = RouterHarness()
    private val routers get() = harness.app.signInStorage.routers

    @Before
    fun start() {
        routers.list().forEach { routers.remove(it.id) }
        harness.launch()
    }

    @After
    fun stop() {
        harness.scenario.close()
    }

    private fun save(name: String, address: String, password: String = PASSWORD): String {
        val result = routers.add(name, address, USER, password.toCharArray())
        assertTrue("not saved: $result", result is SaveResult.Saved)
        return (result as SaveResult.Saved).router.id
    }

    /** A new open of a saved router. */
    private fun open(id: String) {
        harness.onActivity {
            it.signInTrace.clear()
            it.openRouter(id)
        }
    }

    private fun close() {
        harness.onActivity { it.closeRouter() }
        harness.device.waitForIdle()
    }

    private fun outcome(): String = harness.awaitTrace("finished:").removePrefix("finished:")

    /** What [name] received during [block], plus a few quiet seconds: a retry would show. */
    private fun attemptsDuring(name: String, block: () -> Unit): Pair<Int, Int> {
        val before = attempts(name)
        block()
        Thread.sleep(QUIET_MILLIS)
        val after = attempts(name)
        return (after.first - before.first) to (after.second - before.second)
    }

    private fun reload() {
        harness.click("rp-reload")
        Thread.sleep(QUIET_MILLIS)
    }

    // ---- Huawei-like form

    @Test
    fun a1_hg531RightPasswordSignsInOnceThroughTheForm() {
        // through the real add form
        harness.click("rp-add")
        harness.view("rp-name").text = "hg"
        harness.view("rp-address").text = HG531
        harness.view("rp-user").text = USER
        harness.typeSecret("rp-password", PASSWORD)
        harness.screenshot("editor")
        val delta = attemptsDuring("hg531") {
            harness.click("rp-save")
            harness.click("rp-open-hg")
            assertEquals("success", outcome())
        }
        assertEquals("one POST, over https", 1 to 0, delta)
        assertTrue(harness.trace().toString(), "signed-in" in harness.trace())
        assertTrue("no question over https", harness.trace().none { it.startsWith("ask:") })
        harness.screenshot("hg531-signed-in")

        val saved = routers.list().single()
        assertEquals("https", saved.binding?.scheme)
        assertEquals(64, saved.binding?.certSha256?.length)

        harness.clearTrace()
        assertEquals("a reload sends nothing", 0 to 0, attemptsDuring("hg531") { reload() })
        assertEquals(emptyList<String>(), harness.trace())

        assertEquals("session=mock", CookieManager.getInstance().getCookie("https://$HG531"))
        close()
        harness.await("the session wipe") { CookieManager.getInstance().getCookie("https://$HG531") == null }
    }

    @Test
    fun a2_hg531WrongPasswordFailsWithoutARetry() {
        val id = save("hg-wrong", HG531, WRONG_PASSWORD)
        val delta = attemptsDuring("hg531") {
            open(id)
            assertTrue(outcome().startsWith("failed"))
            harness.screenshot("hg531-failed")
            reload()
        }
        assertEquals("exactly one POST", 1 to 0, delta)
        assertTrue(routers.get(id)!!.lastSignInFailed)

        // the next open asks before sending anything
        val again = attemptsDuring("hg531") {
            open(id)
            harness.awaitTrace("ask:ASK")
            harness.click("rp-confirm-deny")
            assertEquals("declined", outcome())
        }
        assertEquals(0 to 0, again)
    }

    // ---- ZyXEL-like single-page app

    @Test
    fun b1_zyxelRightPasswordSignsInOnce() {
        val id = save("zy", ZYXEL)
        val delta = attemptsDuring("zyxel") {
            open(id)
            assertEquals("success", outcome())
            reload()
        }
        assertEquals("one POST, after the app moved itself to https", 1 to 0, delta)
        assertEquals("https", routers.get(id)!!.binding?.scheme)
        harness.screenshot("zyxel-signed-in")
    }

    @Test
    fun b2_zyxelWrongPasswordFailsWithoutARetry() {
        val id = save("zy-wrong", ZYXEL, WRONG_PASSWORD)
        val delta = attemptsDuring("zyxel") {
            open(id)
            assertTrue(outcome().startsWith("failed"))
            harness.screenshot("zyxel-failed")
            reload()
        }
        assertEquals(1 to 0, delta)
        assertTrue(routers.get(id)!!.lastSignInFailed)
    }

    // ---- plain http

    @Test
    fun c1_plainHttpAsksBeforeEverySignIn() {
        val id = save("plain", PLAIN)
        val declined = attemptsDuring("plain") {
            val before = attempts("plain")
            open(id)
            harness.awaitTrace("ask:ASK")
            harness.view("rp-confirm-allow")
            harness.screenshot("plain-question")
            Thread.sleep(QUIET_MILLIS)
            assertEquals("nothing may be sent while asking", before, attempts("plain"))
            harness.click("rp-confirm-deny")
            assertEquals("declined", outcome())
        }
        assertEquals(0 to 0, declined)

        val allowed = attemptsDuring("plain") {
            open(id)
            harness.awaitTrace("ask:ASK")
            harness.click("rp-confirm-allow")
            assertEquals("success", outcome())
        }
        assertEquals(1 to 1, allowed)

        // still asked after a verified success
        assertEquals(
            0 to 0,
            attemptsDuring("plain") {
                open(id)
                harness.awaitTrace("ask:ASK")
            },
        )
        close()
        assertFalse("closing drops the question", harness.shows("rp-confirm-allow"))
    }

    @Test
    fun c2_switchingRoutersCancelsThePendingQuestion() {
        val first = save("plain", PLAIN)
        val second = save("hg", HG531)
        val plain = attempts("plain")
        open(first)
        harness.awaitTrace("ask:ASK")
        val delta = attemptsDuring("hg531") {
            open(second)
            assertEquals("success", outcome())
        }
        assertEquals(1 to 0, delta)
        assertEquals(plain, attempts("plain"))
        assertFalse(harness.shows("rp-confirm-allow"))
        assertFalse("a cancelled question is not a failure", routers.get(first)!!.lastSignInFailed)
    }

    // ---- a changed certificate

    @Test
    fun d1_aChangedCertificateAsksAndCanBeTrustedAgain() {
        val id = save("hg-cert", HG531)
        open(id)
        assertEquals("success", outcome())
        val firstCert = routers.get(id)!!.binding!!.certSha256
        close()
        RouterHarness.control("/rotate?hg531")

        val declined = attemptsDuring("hg531") {
            open(id)
            harness.awaitTrace("ask:CERT_CHANGED")
            harness.view("rp-confirm-update")
            harness.screenshot("cert-changed")
            harness.click("rp-confirm-deny")
            assertEquals("declined", outcome())
        }
        assertEquals(0 to 0, declined)
        assertEquals(firstCert, routers.get(id)!!.binding!!.certSha256)

        val trusted = attemptsDuring("hg531") {
            open(id)
            harness.awaitTrace("ask:CERT_CHANGED")
            harness.click("rp-confirm-update")
            assertEquals("success", outcome())
        }
        assertEquals(1 to 0, trusted)
        assertFalse(firstCert == routers.get(id)!!.binding!!.certSha256)

        open(id)
        assertEquals("success", outcome())
        assertTrue(harness.trace().none { it.startsWith("ask:") })
    }

    // ---- HTTP Basic

    @Test
    fun e1_basicRightPasswordIsAnsweredOnceAfterTheRedirect() {
        // the address has no scheme: http answers 307 to https, and the challenge comes from there
        val id = save("basic", BASIC)
        val delta = attemptsDuring("basic") {
            open(id)
            assertEquals("success", outcome())
            reload()
        }
        // a reload may repeat Chromium's own cached header; the app answered one challenge
        assertTrue("sent over https only: $delta", delta.first >= 1 && delta.second == 0)
        assertTrue("no question over https: ${harness.trace()}", harness.trace().none { it.startsWith("ask:") })
        assertEquals(1, harness.trace().count { it == "signing-in" })
        assertEquals("https", routers.get(id)!!.binding?.scheme)
        assertFalse(harness.shows("rp-auth-ok"))
        harness.screenshot("basic-signed-in")
    }

    @Test
    fun e2_basicWrongPasswordFailsOnceAndOffersTheDialog() {
        val id = save("basic-wrong", BASIC_BAD, WRONG_PASSWORD)
        val delta = attemptsDuring("basicbad") {
            open(id)
            assertTrue(outcome().startsWith("failed (wrong password"))
            harness.view("rp-auth-ok")
            harness.screenshot("basic-failed")
        }
        assertEquals("exactly one Authorization header", 1 to 0, delta)
        assertTrue(routers.get(id)!!.lastSignInFailed)
        harness.click("rp-auth-cancel")
        assertFalse(harness.shows("rp-auth-ok"))
        assertEquals(1, harness.trace().count { it == "signing-in" })
    }

    @Test
    fun e3_basicOverPlainHttpAsksFirst() {
        val id = save("basic-plain", BASIC_PLAIN)
        val delta = attemptsDuring("basicplain") {
            open(id)
            harness.awaitTrace("ask:ASK")
            Thread.sleep(1_000)
            assertEquals(emptyList<String>(), harness.trace().filter { it == "signing-in" })
            harness.click("rp-confirm-allow")
            assertEquals("success", outcome())
        }
        assertTrue("$delta", delta.first >= 1 && delta.first == delta.second)
    }

    // ---- no secret anywhere it should not be

    @Test
    fun z1_thePasswordIsInNeitherLogcatNorTheStoredFiles() {
        // one more sign-in of each kind, so this test also stands alone
        val form = save("hg", HG531)
        open(form)
        assertEquals("success", outcome())
        val spa = save("zy", ZYXEL, WRONG_PASSWORD)
        open(spa)
        assertTrue(outcome().startsWith("failed"))

        val log = harness.shell("logcat -d")
        assertTrue("the log was read", "RouterPage" in log && "signin" in log)
        val secrets = listOf(PASSWORD, WRONG_PASSWORD).flatMap {
            listOf(it, base64(it), base64("$USER:$it"))
        }
        for ((index, secret) in secrets.withIndex()) {
            val hits = log.lineSequence().count { secret in it }
            assertEquals("secret #$index in logcat", 0, hits)
        }

        val files = File(harness.app.filesDir, "signin").listFiles().orEmpty()
        assertTrue(files.any { it.name == "vault.json" })
        for (file in files) {
            val text = file.readText()
            assertTrue(file.name, secrets.none { it in text })
        }
    }

    private fun base64(text: String): String =
        Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP).trimEnd('=')

    private companion object {
        const val USER = "admin"
        const val PASSWORD = "Zq7mockPw-4821xk"
        const val WRONG_PASSWORD = "Wr0ngPw-9137qqz"

        /** Longer than the settle times: anything that would be sent again would have been. */
        const val QUIET_MILLIS = 4_000L
    }
}
