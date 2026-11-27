package io.github.engmohamedhosny.routerpage.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewaysTest {

    // ------------------------------------------------------------------ network states

    @Test
    fun `no Wi-Fi or Ethernet and no mobile data reports NoLan`() {
        val lan = FakeDiscoveryLan(networks = emptyList(), vpnActive = false, cellularActive = false)
        val state = Gateways(lan).inspect()

        assertEquals(NetworkState.NoLan(vpnPresent = false), state)
        assertTrue(Gateways(lan).candidates().isEmpty())
    }

    @Test
    fun `no Wi-Fi or Ethernet with mobile data reports MobileDataOnly`() {
        val lan = FakeDiscoveryLan(networks = emptyList(), vpnActive = true, cellularActive = true)
        val state = Gateways(lan).inspect()

        assertEquals(NetworkState.MobileDataOnly(vpnPresent = true), state)
        assertTrue(state.vpnPresent)
        assertTrue(Gateways(lan).candidates().isEmpty())
    }

    @Test
    fun `default-route gateways precede non-default route gateways in summary and candidates`() {
        val eth = FakeDiscoveryNetwork(
            name = "eth0",
            addresses = listOf(prefix("192.168.1.40/24")),
            gateways = listOf(addr("192.168.1.99"), addr("192.168.1.2")),
            defaultGateways = listOf(addr("192.168.1.2")),
        )

        val summary = Gateways.summarize(eth)
        assertEquals(listOf("192.168.1.2", "192.168.1.99"), summary.gateways.map { it.hostAddress })
        assertEquals(
            listOf("192.168.1.2", "192.168.1.99", "192.168.1.1", "192.168.1.254", "192.168.1.250"),
            Gateways.candidatesFor(eth).map { it.hostAddress },
        )
    }

    @Test
    fun `APIPA own address without private address reports Apipa and emits no candidates`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("169.254.42.19/16"), prefix("fe80::1234/64")),
            gateways = emptyList(),
            defaultV4 = false,
        )
        val lan = FakeDiscoveryLan(networks = listOf(wifi), vpnActive = false)
        val gateways = Gateways(lan)

        val state = gateways.inspect()
        assertTrue("expected Apipa, got $state", state is NetworkState.Apipa)
        val apipa = state as NetworkState.Apipa
        assertEquals(listOf(addr("169.254.42.19")), apipa.apipaAddresses)
        assertFalse(apipa.vpnPresent)
        assertTrue(apipa.networks.single().hasApipa)
        assertTrue(gateways.candidates().isEmpty())
    }

    @Test
    fun `VPN present is surfaced on Ready state without blocking discovery`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.23/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val lan = FakeDiscoveryLan(networks = listOf(wifi), vpnActive = true)
        val gateways = Gateways(lan)

        val state = gateways.inspect()
        assertTrue(state is NetworkState.Ready)
        val ready = state as NetworkState.Ready
        assertTrue(ready.vpnPresent)
        assertEquals(listOf(addr("192.168.1.1")), ready.networks.single().gateways)
        assertEquals(listOf("192.168.1.0/24"), ready.networks.single().subnets.map { it.cidr })
        assertEquals(
            listOf("192.168.1.1", "192.168.1.254", "192.168.1.250"),
            gateways.candidates().map { it.hostAddress },
        )
    }

    @Test
    fun `secondary APIPA interface does not hide a usable primary LAN interface`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val eth = FakeDiscoveryNetwork(
            name = "eth0",
            addresses = listOf(prefix("169.254.9.9/16")),
            gateways = emptyList(),
        )
        val state = Gateways(FakeDiscoveryLan(listOf(wifi, eth))).inspect()

        assertTrue(state is NetworkState.Ready)
        val ready = state as NetworkState.Ready
        assertEquals(listOf(addr("169.254.9.9")), ready.apipaAddresses)
        assertEquals(2, ready.networks.size)
    }

    // ------------------------------------------------------------------ candidate generation

    @Test
    fun `standard slash-24 puts gateway first, de-duplicates, and skips own IP`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.250/24")),
            gateways = listOf(addr("192.168.1.1"), addr("192.168.1.1")),
        )

        val candidates = Gateways.candidatesFor(wifi).map { it.hostAddress }

        // .1 is de-duped with gateway, .250 is our own IP so skipped.
        assertEquals(listOf("192.168.1.1", "192.168.1.254"), candidates)
    }

    @Test
    fun `non-standard gateway precedes dot-1 dot-254 dot-250`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.40/24")),
            gateways = listOf(addr("192.168.1.2")),
        )

        val candidates = Gateways.candidatesFor(wifi).map { it.hostAddress }

        assertEquals(
            listOf("192.168.1.2", "192.168.1.1", "192.168.1.254", "192.168.1.250"),
            candidates,
        )
    }

    @Test
    fun `private-only filter rejects public, APIPA, loopback and link-local addresses`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(
                prefix("203.0.113.10/24"),
                prefix("169.254.5.5/16"),
                prefix("127.0.0.1/8"),
                prefix("fe80::1/64"),
                prefix("100.64.2.15/24"), // CGNAT 100.64/10 is in scope
            ),
            gateways = listOf(
                addr("8.8.8.8"),
                addr("169.254.0.1"),
                addr("127.0.0.1"),
                addr("fe80::2"),
                addr("fd12:3456:789a::1"), // ULA fc00::/7 is private
            ),
        )

        val candidates = Gateways.candidatesFor(wifi).map { it.hostAddress }

        assertEquals(
            listOf("fd12:3456:789a:0:0:0:0:1", "100.64.2.1", "100.64.2.254", "100.64.2.250"),
            candidates,
        )
    }

    @Test
    fun `slash-16 prefix stays bounded to gateway and own slash-24s plus subnet base`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("10.0.5.42/16")),
            gateways = listOf(addr("10.0.0.1")),
        )

        val candidates = Gateways.candidatesFor(wifi).map { it.hostAddress }

        assertEquals(
            listOf("10.0.0.1", "10.0.0.254", "10.0.0.250", "10.0.5.1", "10.0.5.254", "10.0.5.250"),
            candidates,
        )
    }

    @Test
    fun `slash-16 without gateway still includes own slash-24 and subnet base dot-1`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("172.16.8.10/16")),
            gateways = emptyList(),
        )

        val candidates = Gateways.candidatesFor(wifi).map { it.hostAddress }

        assertEquals(
            listOf("172.16.8.1", "172.16.8.254", "172.16.8.250", "172.16.0.1"),
            candidates,
        )
    }

    @Test
    fun `slash-30 prefix never generates addresses outside the subnet or network-broadcast`() {
        // 192.168.1.4/30 -> network=.4, usable=.5 & .6 (own), broadcast=.7.
        val eth = FakeDiscoveryNetwork(
            name = "eth0",
            addresses = listOf(prefix("192.168.1.6/30")),
            gateways = emptyList(),
        )

        val candidates = Gateways.candidatesFor(eth).map { it.hostAddress }

        assertEquals(listOf("192.168.1.5"), candidates)

        // 192.168.1.0/30 -> network=.0, usable=.1 & .2 (own), broadcast=.3; .254/.250 must NOT appear.
        val eth2 = FakeDiscoveryNetwork(
            name = "eth1",
            addresses = listOf(prefix("192.168.1.2/30")),
            gateways = listOf(addr("192.168.1.1")),
        )
        assertEquals(listOf("192.168.1.1"), Gateways.candidatesFor(eth2).map { it.hostAddress })
    }

    @Test
    fun `slash-25, slash-31 and slash-32 edge prefixes behave cleanly`() {
        // 192.168.1.128/25 -> .1 is outside, .129/.254/.250 are inside.
        val net25 = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.130/25")),
            gateways = emptyList(),
        )
        assertEquals(
            listOf("192.168.1.129", "192.168.1.254", "192.168.1.250"),
            Gateways.candidatesFor(net25).map { it.hostAddress },
        )

        // RFC 3021 /31 point-to-point -> peer is own XOR 1.
        val net31 = FakeDiscoveryNetwork(
            name = "eth0",
            addresses = listOf(prefix("10.10.0.1/31")),
            gateways = emptyList(),
        )
        assertEquals(listOf("10.10.0.0"), Gateways.candidatesFor(net31).map { it.hostAddress })

        // /32 host route -> only gateway, no bogus peers.
        val net32 = FakeDiscoveryNetwork(
            name = "eth1",
            addresses = listOf(prefix("10.10.0.5/32")),
            gateways = listOf(addr("10.10.0.1")),
        )
        assertEquals(listOf("10.10.0.1"), Gateways.candidatesFor(net32).map { it.hostAddress })
    }

    @Test
    fun `candidates across multiple networks de-duplicate and exclude all own IPs`() {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.20/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val eth = FakeDiscoveryNetwork(
            name = "eth0",
            addresses = listOf(prefix("192.168.1.254/24")),
            gateways = listOf(addr("192.168.1.1")),
        )

        val candidates = Gateways.candidatesFor(listOf(wifi, eth)).map { it.hostAddress }

        // 192.168.1.254 is eth0's own IP so it is excluded across the combined list.
        assertEquals(listOf("192.168.1.1", "192.168.1.250"), candidates)
    }
}
