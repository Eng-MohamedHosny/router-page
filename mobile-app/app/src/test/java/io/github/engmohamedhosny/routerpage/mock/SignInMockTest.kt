package io.github.engmohamedhosny.routerpage.mock

import io.github.engmohamedhosny.routerpage.proxy.ProxyListener
import io.github.engmohamedhosny.routerpage.proxy.UpstreamTlsInfo
import io.github.engmohamedhosny.routerpage.signin.UpstreamCertStore
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sign-in mocks behave as the instrumented tests assume, and the proxy's report feeds the cert store. */
class SignInMockTest {

    private val certs = UpstreamCertStore()
    private val listener = object : ProxyListener {
        override fun onUpstreamTls(info: UpstreamTlsInfo) =
            certs.record(info.host, info.address.hostAddress!!, info.port, info.certificateSha256)
    }

    private fun get(client: ProxyClient, port: Int, request: String): String = client.tls("127.0.0.1", port).use {
        it.send(request)
        readReply(it).let { reply -> reply.status + "\n" + reply.body }
    }

    private fun post(path: String, body: String) =
        "POST $path HTTP/1.1\r\nHost: x\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    @Test
    fun formMockRedirectsCountsAttemptsAndRotatesItsCertificate() {
        SignInMocks(basePort = 0).use { mocks ->
            ProxyClient(listener = listener).use { client ->
                val port = mocks.hg531.port
                val redirect = client.forward("GET", "http://127.0.0.1:$port/")
                assertTrue(redirect.status, " 307 " in redirect.status)

                assertTrue("txt_Password" in get(client, port, "GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n"))
                val first = certs.lookup("127.0.0.1", port)!!
                assertEquals("127.0.0.1", first.ip)

                val password = Base64.getEncoder().encodeToString(MockSignIn.PASSWORD.toByteArray()).replace("=", "%3D")
                val right = get(client, port, post("/index/login.cgi", "Username=admin&Password=$password"))
                assertTrue(right, " 302 " in right)
                val wrong = get(client, port, post("/index/login.cgi", "Username=admin&Password=bm8%3D"))
                assertTrue("incorrect" in wrong)
                assertEquals(2, mocks.hg531.attempts.get())
                assertEquals(0, mocks.hg531.plainAttempts.get())

                mocks.hg531.rotateCertificate()
                get(client, port, "GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
                assertFalse(first.sha256.contentEquals(certs.lookup("127.0.0.1", port)!!.sha256))
            }
        }
    }

    @Test
    fun spaAndBasicMocksJudgeTheCredential() {
        SignInMocks(basePort = 0).use { mocks ->
            ProxyClient(listener = listener).use { client ->
                val password = Base64.getEncoder().encodeToString(MockSignIn.PASSWORD.toByteArray())
                val login = get(
                    client, mocks.zyxel.port,
                    post("/UserLogin", """{"Input_Account":"admin","Input_Passwd":"$password"}"""),
                )
                assertTrue(login, "ZCFG_SUCCESS" in login)
                assertEquals(1, mocks.zyxel.attempts.get())

                val challenge = get(client, mocks.basic.port, "GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
                assertTrue(challenge, " 401 " in challenge)
                assertEquals(0, mocks.basic.attempts.get())
                val auth = Base64.getEncoder().encodeToString("admin:${MockSignIn.PASSWORD}".toByteArray())
                val home = get(
                    client, mocks.basic.port,
                    "GET / HTTP/1.1\r\nHost: x\r\nAuthorization: Basic $auth\r\nConnection: close\r\n\r\n",
                )
                assertArrayEquals(arrayOf(true, true), arrayOf(" 200 " in home, mocks.basic.attempts.get() == 1))
            }
        }
    }
}
