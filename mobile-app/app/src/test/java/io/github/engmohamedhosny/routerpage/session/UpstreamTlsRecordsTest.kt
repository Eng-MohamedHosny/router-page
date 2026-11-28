package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.proxy.UpstreamTlsInfo
import java.net.InetAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpstreamTlsRecordsTest {

    private val address = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1))

    private fun info(host: String, port: Int, version: String, der: ByteArray?) =
        UpstreamTlsInfo(host, address, port, 1, version, "TLS_RSA_WITH_AES_256_CBC_SHA", false, der)

    @Test
    fun `the last handshake of each host and port feeds the badge and the pin`() {
        val records = UpstreamTlsRecords()
        assertNull(records.lookup("router.lan", 443))

        records.onUpstreamTls(info("router.lan", 443, "TLS 1.0", byteArrayOf(1)))
        records.onUpstreamTls(info("router.lan", 8443, "TLS 1.2", byteArrayOf(2)))
        assertEquals("TLS 1.0", records.lookup("Router.LAN.", 443)!!.version)
        assertEquals("TLS 1.2", records.lookup("router.lan", 8443)!!.version)
        val cert = records.certs.lookup("router.lan", 443)!!
        assertEquals("192.168.1.1", cert.ip)
        assertArrayEquals(info("router.lan", 443, "", byteArrayOf(1)).certificateSha256, cert.sha256)

        // a later handshake without a certificate leaves nothing to pin
        records.onUpstreamTls(info("router.lan", 443, "TLS 1.1", null))
        assertEquals("TLS 1.1", records.lookup("router.lan", 443)!!.version)
        assertNull(records.certs.lookup("router.lan", 443))
    }

    @Test
    fun `short bodies are recorded per normalized host and port`() {
        val records = UpstreamTlsRecords()
        assertNull(records.lookupShortBody("192.168.1.1", 80))

        records.onShortBody("Router.LAN.", 80, 1000L, 200L)
        records.onShortBody("router.lan", 8080, 500L, 120L)

        assertEquals(ShortBodyInfo(1000L, 200L), records.lookupShortBody("router.lan", 80))
        assertEquals(ShortBodyInfo(500L, 120L), records.lookupShortBody("ROUTER.LAN.", 8080))
        assertNull(records.lookupShortBody("router.lan", 443))

        // latest short body overwrites prior value for the same host:port
        records.onShortBody("router.lan", 80, 2048L, 512L)
        assertEquals(ShortBodyInfo(2048L, 512L), records.lookupShortBody("router.lan", 80))
    }
}
