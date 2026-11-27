package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.proxy.ProxyCredentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyAuthGateTest {

    private val credentials = ProxyCredentials.random()
    private val gate = ProxyAuthGate(credentials)

    private fun supplies(host: String?, realm: String?) = gate.onChallenge(host, realm) is ProxyAuthGate.Decision.Supply

    @Test
    fun `only the loopback proxy with the secret realm gets the credential`() {
        assertTrue(supplies("127.0.0.1", credentials.realm))
        assertFalse("WebView appends no port", supplies("127.0.0.1:4321", credentials.realm))
        assertFalse(supplies("localhost", credentials.realm))
        assertFalse(supplies("192.168.1.1", credentials.realm))
        assertFalse(supplies("127.0.0.1", "Mock Router"))
        assertFalse(supplies("127.0.0.1", null))
        assertFalse(supplies(null, credentials.realm))
    }

    @Test
    fun `consecutive challenges are capped until the proxy accepts one`() {
        repeat(3) { assertTrue(supplies("127.0.0.1", credentials.realm)) }
        assertEquals(ProxyAuthGate.Decision.GiveUp, gate.onChallenge("127.0.0.1", credentials.realm))

        gate.onAuthenticated()

        assertTrue(supplies("127.0.0.1", credentials.realm))
    }

    @Test
    fun `the credential never shows up in a string form`() {
        assertFalse(credentials.toString().contains(credentials.password))
    }
}
