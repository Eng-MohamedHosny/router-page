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

    @Test
    fun digestKeepAliveAndAltPortMocksBehaveAsExpected() {
        SignInMocks(basePort = 0).use { mocks ->
            ProxyClient(listener = listener).use { client ->
                // Digest over https (with http -> 307 -> https redirect)
                val redirect = client.forward("GET", "http://127.0.0.1:${mocks.digest.port}/")
                assertTrue(redirect.status, " 307 " in redirect.status)

                val httpsChallenge = client.tls("127.0.0.1", mocks.digest.port).use { tls ->
                    tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
                    readReply(tls)
                }
                assertTrue(httpsChallenge.status, " 401 " in httpsChallenge.status)
                val digestHeader = SignInMock.digestAuthorization(
                    "GET", "/", httpsChallenge.head.first("WWW-Authenticate")!!,
                )
                val digestOk = get(
                    client, mocks.digest.port,
                    "GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: $digestHeader\r\nConnection: close\r\n\r\n",
                )
                assertTrue(digestOk, " 200 " in digestOk && "Digest home" in digestOk)
                assertEquals(1, mocks.digest.attempts.get())
                assertEquals(0, mocks.digest.plainAttempts.get())

                // Digest over plain http (self-registers auth gate; arm before sending answer)
                val plainChallenge = client.forward("GET", "http://127.0.0.1:${mocks.digestPlain.port}/")
                assertTrue(plainChallenge.status, " 401 " in plainChallenge.status)
                val plainDigest = SignInMock.digestAuthorization(
                    "GET", "/", plainChallenge.head.first("WWW-Authenticate")!!,
                )
                client.proxy.armAuth("127.0.0.1")
                val plainOk = client.forward(
                    "GET", "http://127.0.0.1:${mocks.digestPlain.port}/",
                    headers = "Authorization: $plainDigest\r\n",
                )
                assertTrue(plainOk.status, " 200 " in plainOk.status)
                assertTrue(plainOk.body, "Digest home" in plainOk.body)
                assertEquals(1, mocks.digestPlain.attempts.get())
                assertEquals(1, mocks.digestPlain.plainAttempts.get())

                // Keep-alive router: GET / is 200 (public) and keeps connection open; GET /admin needs Basic
                val basicCred = "Basic " + Base64.getEncoder().encodeToString("admin:${MockSignIn.PASSWORD}".toByteArray())
                client.tls("127.0.0.1", mocks.basicKeepAlive.port).use { tls ->
                    tls.send("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
                    val input = java.io.BufferedInputStream(tls.getInputStream())
                    val head1 = io.github.engmohamedhosny.routerpage.proxy.HttpHead.read(input)!!
                    val len1 = head1.first("Content-Length")!!.toInt()
                    val body1 = ByteArray(len1).also { buf ->
                        var off = 0
                        while (off < len1) off += input.read(buf, off, len1 - off)
                    }.toString(Charsets.UTF_8)
                    assertTrue(head1.startLine, " 200 " in head1.startLine)
                    assertTrue(body1, "/admin" in body1)

                    // Second request on same keep-alive socket
                    tls.send("GET /admin HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: $basicCred\r\n\r\n")
                    val head2 = io.github.engmohamedhosny.routerpage.proxy.HttpHead.read(input)!!
                    assertTrue(head2.startLine, " 200 " in head2.startLine)
                }

                // Non-standard-port variant: distinct port from mocks.basic
                assertTrue(mocks.basicAltPort.port != mocks.basic.port)
                val altChallenge = get(client, mocks.basicAltPort.port, "GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
                assertTrue(altChallenge, " 401 " in altChallenge)
            }
        }
    }
}
