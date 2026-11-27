package io.github.engmohamedhosny.routerpage.proxy

import io.github.engmohamedhosny.routerpage.web.CertPolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey

class EphemeralCaTest {

    private val ca = EphemeralCa()

    @Test
    fun `leaf is an EC P-256 ECDSA certificate signed by this CA`() {
        val leaf = ca.leafFor("192.168.1.1")

        leaf.certificate.verify(ca.caCertificate.publicKey)
        leaf.certificate.checkValidity()
        assertEquals("SHA256withECDSA", leaf.certificate.sigAlgName.replace("WITH", "with"))
        assertEquals(256, (leaf.certificate.publicKey as ECPublicKey).params.curve.field.fieldSize)
        assertEquals(-1, leaf.certificate.basicConstraints) // not a CA
        assertTrue(ca.caCertificate.basicConstraints >= 0)
        assertEquals(listOf("1.3.6.1.5.5.7.3.1"), leaf.certificate.extendedKeyUsage)
    }

    @Test
    fun `SAN is an IP for literals and a DNS name otherwise`() {
        fun san(host: String) = ca.leafFor(host).certificate.subjectAlternativeNames.single().let { it[0] to it[1] }

        assertEquals(7 to "192.168.1.1", san("192.168.1.1"))
        assertEquals(2 to "mediarouter.home", san("MediaRouter.Home."))
        assertEquals(7, san("[fd00::1]").first)
    }

    @Test
    fun `one leaf per host, remembered byte for byte`() {
        val leaf = ca.leafFor("192.168.1.1")

        assertSame(leaf, ca.leafFor("192.168.1.1"))
        assertArrayEquals(leaf.der, ca.mintedDer("192.168.1.1"))
        // What the WebView hands back is a re-encoding of the parsed certificate.
        val reparsed = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(leaf.der)) as X509Certificate
        assertArrayEquals(leaf.der, reparsed.encoded)
        assertFalse(leaf.der.contentEquals(ca.leafFor("192.168.1.2").der))
        assertNull(ca.mintedDer("192.168.1.3"))
    }

    @Test
    fun `proceed only for the exact leaf minted for that host`() {
        val leaf = ca.leafFor("192.168.1.1")
        ca.leafFor("192.168.1.2")
        val otherLaunch = EphemeralCa().leafFor("192.168.1.1")

        assertTrue(CertPolicy.matches("192.168.1.1", leaf.der, ca::mintedDer))
        assertFalse("wrong host", CertPolicy.matches("192.168.1.2", leaf.der, ca::mintedDer))
        assertFalse("unknown host", CertPolicy.matches("192.168.1.9", leaf.der, ca::mintedDer))
        assertFalse("another CA", CertPolicy.matches("192.168.1.1", otherLaunch.der, ca::mintedDer))
        assertFalse("no certificate", CertPolicy.matches("192.168.1.1", null, ca::mintedDer))
        assertFalse("no host", CertPolicy.matches(null, leaf.der, ca::mintedDer))
    }
}
