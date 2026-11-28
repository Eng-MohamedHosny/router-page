package io.github.engmohamedhosny.routerpage

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.BASIC
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.BASIC_PLAIN
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.DIGEST
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.DIGEST_PLAIN
import io.github.engmohamedhosny.routerpage.RouterHarness.Companion.attempts
import io.github.engmohamedhosny.routerpage.signin.SaveResult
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
 * The HTTP auth cache gate end to end (plan §18): Chromium keeps a Basic or Digest credential for
 * the life of the process, and a router opened again must still get nothing until the app answers a
 * new challenge. JVM mock routers only.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AuthGateFlowTest {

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

    private fun attemptsDuring(name: String, block: () -> Unit): Pair<Int, Int> {
        val before = attempts(name)
        block()
        Thread.sleep(QUIET_MILLIS)
        val after = attempts(name)
        return (after.first - before.first) to (after.second - before.second)
    }

    /** One automatic sign-in; a plain-http router asks first, which needs a challenge too. */
    private fun signIn(id: String, plain: Boolean) {
        open(id)
        if (plain) {
            harness.awaitTrace("ask:ASK")
            harness.click("rp-confirm-allow")
        }
        assertEquals("success", outcome())
    }

    private fun manualSignIn(password: String = PASSWORD) {
        harness.view("rp-auth-user").text = USER
        harness.typeSecret("rp-auth-password", password)
        harness.click("rp-auth-ok")
    }

    /**
     * Sign in, close, sign in again: the second open is challenged again. Then forget the sign-in:
     * the next open is challenged once more, and the router receives nothing until the user types.
     */
    private fun closeAndForget(mock: String, address: String, plain: Boolean) {
        val id = save(mock, address)
        val once = 1 to if (plain) 1 else 0

        assertEquals("first open", once, attemptsDuring(mock) { signIn(id, plain) })
        close()
        // without the gate Chromium sends its cached credential and the app is never asked
        assertEquals("reopen after close", once, attemptsDuring(mock) { signIn(id, plain) })
        close()

        harness.onActivity { it.forgetSignIn(id) }
        val silent = attemptsDuring(mock) {
            open(id)
            harness.view("rp-auth-ok")
        }
        assertEquals("nothing may be sent after Forget", 0 to 0, silent)
        assertTrue(harness.trace().toString(), harness.trace().none { it == "signing-in" })

        // the user's own answer passes the gate
        assertEquals("the typed answer", once, attemptsDuring(mock) { manualSignIn() })
        assertFalse(harness.shows("rp-auth-ok"))
        close()

        // and does not outlive the close either
        val again = attemptsDuring(mock) {
            open(id)
            harness.view("rp-auth-ok")
        }
        assertEquals("nothing may be sent on the next open", 0 to 0, again)
        harness.click("rp-auth-cancel")
        close()
    }

    @Test
    fun a_basicOverHttps() = closeAndForget("basic", BASIC, plain = false)

    @Test
    fun b_basicOverPlainHttp() = closeAndForget("basicplain", BASIC_PLAIN, plain = true)

    @Test
    fun c_digestOverHttps() = closeAndForget("digest", DIGEST, plain = false)

    @Test
    fun d_digestOverPlainHttp() = closeAndForget("digestplain", DIGEST_PLAIN, plain = true)

    @Test
    fun e_aWrongPasswordIsOneAttemptAndTheTypedOneStillPasses() {
        val id = save("digest-wrong", DIGEST, WRONG_PASSWORD)
        val wrong = attemptsDuring("digest") {
            open(id)
            assertTrue(outcome().startsWith("failed (wrong password"))
            harness.view("rp-auth-ok")
        }
        assertEquals("exactly one Authorization header", 1 to 0, wrong)
        assertTrue(routers.get(id)!!.lastSignInFailed)

        // disarmed by the failure, armed again by the answer
        assertEquals(1 to 0, attemptsDuring("digest") { manualSignIn() })
        assertFalse(harness.shows("rp-auth-ok"))
        assertEquals(1, harness.trace().count { it == "signing-in" })
    }

    private companion object {
        const val USER = "admin"
        const val PASSWORD = "Zq7mockPw-4821xk"
        const val WRONG_PASSWORD = "Wr0ngPw-9137qqz"
        const val QUIET_MILLIS = 4_000L
    }
}
