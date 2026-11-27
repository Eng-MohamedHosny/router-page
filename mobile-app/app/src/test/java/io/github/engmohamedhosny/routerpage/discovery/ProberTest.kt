package io.github.engmohamedhosny.routerpage.discovery

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.ScriptedServer
import io.github.engmohamedhosny.routerpage.net.LanDialer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ProberTest {

    private val closeables = ArrayList<AutoCloseable>()

    @After
    fun tearDown() {
        closeables.forEach { runCatching { it.close() } }
    }

    private fun <T : AutoCloseable> track(resource: T): T = resource.also { closeables += it }

    // ------------------------------------------------------------------ HTTPS via TLS 1.0 mock

    @Test
    fun `probes TLS 1_0 MockRouter over bound LanDialer socket and reads version, cipher, cert and title`() = runBlocking {
        val router = track(MockRouter())
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.250")),
        )
        val lan = FakeDiscoveryLan(listOf(wifi))
        val attempts = CopyOnWriteArrayList<InetSocketAddress>()
        val dialer = remappingLanDialer(lan, attempts) { ep ->
            when {
                ep.address.hostAddress == "192.168.1.250" && ep.port == 443 ->
                    RemappingSocket.SocketAction.ForwardToLoopback(router.ports.https)
                ep.address.hostAddress == "192.168.1.250" && ep.port == 80 ->
                    RemappingSocket.SocketAction.ForwardToLoopback(router.ports.http)
                else -> RemappingSocket.SocketAction.Refuse
            }
        }

        val prober = Prober(dialer = dialer)
        val results = prober.probe(listOf(addr("192.168.1.250"))).toList()

        assertEquals(1, results.size)
        val found = results.single()
        assertEquals("192.168.1.250", found.hostAddress)
        assertEquals(listOf(443, 80), found.openPorts)
        assertEquals(RouterScheme.HTTPS, found.preferredScheme)
        assertEquals(443, found.preferredPort)
        assertTrue(found.roundTripMillis >= 1L)

        // Single rung-1 handshake succeeded against the TLS 1.0 + blackhole mock without hitting blackhole.
        assertEquals(0, router.blackholed.get())
        val tls = requireNotNull(found.tls)
        assertEquals("TLS 1.0", tls.version)
        assertEquals("TLS_RSA_WITH_AES_256_CBC_SHA", tls.cipherSuite)
        assertFalse(tls.secureRenegotiation)
        val cert = requireNotNull(tls.cert)
        assertEquals("CN=mediarouter.home", cert.subject)
        assertEquals("CN=mediarouter.home", cert.issuer)
        assertTrue(cert.isSelfSigned)

        // Title came from HTTPS GET / (HTTP / was a 307 redirect with empty body).
        assertEquals("Mock router login", found.title)
        assertEquals("Mock router login", found.modelGuess)

        // Every socket was bound to wlan0 via LanDialer.
        assertEquals(2, wifi.boundSockets.size)
        // Only GET requests were ever sent, with no Authorization or Cookie headers.
        assertTrue(router.requests.isNotEmpty())
        assertTrue(router.requests.all { it.method == "GET" && it.path == "/" })
        assertTrue(router.requests.all { it.headers.first("Authorization") == null && it.headers.first("Cookie") == null })
        // Standard ports only (no 8080/8443) and no retries (2 dials total).
        assertEquals(setOf(443, 80), attempts.map { it.port }.toSet())
        assertEquals(2, attempts.size)
    }

    // ------------------------------------------------------------------ 8080/8443 on demand

    @Test
    fun `8080 and 8443 are probed only when includeAlternatePorts is true`() = runBlocking {
        val http8080 = track(
            ScriptedServer.replying(
                "HTTP/1.1 200 OK\r\nServer: RouterHTTP\r\nContent-Length: 26\r\n\r\n<title>VMG3625-T50B</title>",
            ),
        )
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val attempts = CopyOnWriteArrayList<InetSocketAddress>()
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi)), attempts) { ep ->
            if (ep.address.hostAddress == "192.168.1.1" && ep.port == 8080) {
                RemappingSocket.SocketAction.ForwardToLoopback(http8080.port)
            } else {
                RemappingSocket.SocketAction.Refuse
            }
        }

        val prober = Prober(dialer = dialer)

        // Default: 8080/8443 not touched.
        val defaultResults = prober.probe(listOf(addr("192.168.1.1"))).toList()
        assertTrue(defaultResults.isEmpty())
        assertEquals(setOf(443, 80), attempts.map { it.port }.toSet())

        // On demand: 8080/8443 probed and 8080 answers.
        attempts.clear()
        val altResults = prober.probe(
            listOf(addr("192.168.1.1")),
            ProbeOptions(includeAlternatePorts = true),
        ).toList()

        assertEquals(setOf(443, 80, 8443, 8080), attempts.map { it.port }.toSet())
        assertEquals(1, altResults.size)
        val found = altResults.single()
        assertEquals(listOf(8080), found.openPorts)
        assertEquals(RouterScheme.HTTP, found.preferredScheme)
        assertEquals(8080, found.preferredPort)
        assertNull(found.tls)
        assertEquals("Zyxel VMG3625-T50B", found.modelGuess)
    }

    // ------------------------------------------------------------------ 16 KB response cap

    @Test
    fun `HTTP probe reads at most 16 KB even from an oversized page`() = runBlocking {
        val bytesWritten = AtomicInteger(0)
        val hugeServer = track(
            ScriptedServer { input, output ->
                head(input)
                val head = "HTTP/1.1 200 OK\r\nServer: HugeBox\r\nContent-Type: text/html\r\n\r\n"
                output.write(head.toByteArray(Charsets.ISO_8859_1))
                // Stream 128 KB with no </title> until the end (well past 16 KB).
                val chunk = ByteArray(4096) { 'a'.code.toByte() }
                runCatching {
                    repeat(32) {
                        output.write(chunk)
                        output.flush()
                        bytesWritten.addAndGet(chunk.size)
                    }
                    output.write("<title>TooFar</title>".toByteArray(Charsets.ISO_8859_1))
                    output.flush()
                }
            },
        )
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { ep ->
            if (ep.port == 80) RemappingSocket.SocketAction.ForwardToLoopback(hugeServer.port)
            else RemappingSocket.SocketAction.Refuse
        }

        val found = Prober(dialer = dialer).probe(listOf(addr("192.168.1.1"))).toList().single()

        assertEquals("HugeBox", found.serverHeader)
        // Title past 16 KB was never read.
        assertNull(found.title)
        assertEquals("HugeBox", found.modelGuess)
    }

    // ------------------------------------------------------------------ timeouts don't stall

    @Test
    fun `silent connect and silent read timeouts finish within budget and do not stall`() = runBlocking {
        val silentServer = track(ScriptedServer.silent())
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { ep ->
            when {
                // .1 answers TCP on :80 but never sends a byte (silent read).
                ep.address.hostAddress == "192.168.1.1" && ep.port == 80 ->
                    RemappingSocket.SocketAction.ForwardToLoopback(silentServer.port)
                // Everything else blackholes TCP SYN (silent connect).
                else -> RemappingSocket.SocketAction.Stall()
            }
        }

        val options = ProbeOptions(
            connectTimeoutMillis = 250,
            readTimeoutMillis = 250,
            maxConcurrentSockets = 8,
        )
        val candidates = listOf(
            addr("192.168.1.1"),
            addr("192.168.1.254"),
            addr("192.168.1.250"),
            addr("192.168.1.2"),
        )

        val started = System.nanoTime()
        val results = Prober(dialer = dialer).probe(candidates, options).toList()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        // 4 candidates x 2 ports = 8 concurrent sockets; all run concurrently so total <= ~1.5 s
        // (budget = 250ms connect + 250ms read + scheduling margin).
        assertTrue("expected scan within 1500 ms, took $elapsedMs ms", elapsedMs < 1_500L)
        assertEquals(1, results.size)
        assertEquals("192.168.1.1", results.single().hostAddress)
        assertEquals(listOf(80), results.single().openPorts)
        assertEquals(RouterScheme.HTTP, results.single().preferredScheme)
    }

    // ------------------------------------------------------------------ bounded concurrency

    @Test
    fun `socket concurrency never exceeds maxConcurrentSockets`() = runBlocking {
        val slowServer = track(
            ScriptedServer { input, output ->
                head(input)
                Thread.sleep(80)
                output.write("HTTP/1.1 200 OK\r\nContent-Length: 19\r\n\r\n<title>Box</title>".toByteArray())
                output.flush()
            },
        )
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val baseDialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { ep ->
            if (ep.port == 80) RemappingSocket.SocketAction.ForwardToLoopback(slowServer.port)
            else RemappingSocket.SocketAction.Refuse
        }
        val tracker = TrackingDialer(baseDialer)

        val candidates = (1..10).map { addr("192.168.1.$it") }
        val results = Prober(dialer = tracker)
            .probe(candidates, ProbeOptions(maxConcurrentSockets = 3, connectTimeoutMillis = 1000, readTimeoutMillis = 1000))
            .toList()

        assertEquals(10, results.size)
        assertTrue("peak concurrent sockets was ${tracker.peakActive.get()}, limit was 3", tracker.peakActive.get() <= 3)
        // 10 hosts x 2 ports, no retries.
        assertEquals(20, tracker.totalConnects.get())
    }

    // ------------------------------------------------------------------ cancellation

    @Test
    fun `cancelling discovery immediately closes stalled sockets and stops probing`() = runBlocking {
        val stallStarted = CountDownLatch(2)
        val stallClosed = CountDownLatch(2)
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { _ ->
            stallStarted.countDown()
            RemappingSocket.SocketAction.Stall(stallClosed)
        }

        val prober = Prober(dialer = dialer)
        val started = System.nanoTime()
        val job = launch(Dispatchers.Default) {
            prober.probe(
                listOf(addr("192.168.1.1"), addr("192.168.1.254")),
                ProbeOptions(connectTimeoutMillis = 10_000, readTimeoutMillis = 10_000),
            ).collect {}
        }

        assertTrue(
            "probes did not start in time",
            withContext(Dispatchers.IO) { stallStarted.await(2, TimeUnit.SECONDS) },
        )
        job.cancel()
        job.join()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertTrue(
            "sockets were not closed on cancellation",
            withContext(Dispatchers.IO) { stallClosed.await(2, TimeUnit.SECONDS) },
        )
        assertTrue("cancellation should be immediate, took $elapsedMs ms", elapsedMs < 2_000L)
    }

    @Test
    fun `results stream immediately and flow first cancels slower sibling candidates`() = runBlocking {
        val fastHttp = track(
            ScriptedServer.replying("HTTP/1.1 200 OK\r\nContent-Length: 21\r\n\r\n<title>HG531</title>"),
        )
        val stallClosed = CountDownLatch(1)
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { ep ->
            when {
                ep.address.hostAddress == "192.168.1.1" && ep.port == 80 ->
                    RemappingSocket.SocketAction.ForwardToLoopback(fastHttp.port)
                ep.address.hostAddress == "192.168.1.1" ->
                    RemappingSocket.SocketAction.Refuse
                else -> RemappingSocket.SocketAction.Stall(stallClosed)
            }
        }

        val started = System.nanoTime()
        val first = Prober(dialer = dialer).probe(
            listOf(addr("192.168.1.1"), addr("192.168.1.254")),
            ProbeOptions(connectTimeoutMillis = 10_000, readTimeoutMillis = 10_000),
        ).first()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertEquals("192.168.1.1", first.hostAddress)
        assertEquals("Huawei HG531", first.modelGuess)
        assertTrue("expected fast streaming before sibling timeout; took $elapsedMs ms", elapsedMs < 1_500L)
        assertTrue(
            "sibling stalled socket should close when flow collection ends",
            withContext(Dispatchers.IO) { stallClosed.await(2, TimeUnit.SECONDS) },
        )
    }

    @Test
    fun `prefers HTTP when HTTPS port accepts TCP but fails TLS rung 1`() = runBlocking {
        val brokenHttps = track(
            ScriptedServer { _, output ->
                // Send plain non-TLS garbage and close.
                output.write("NOT-TLS\r\n".toByteArray())
                output.flush()
            },
        )
        val goodHttp = track(
            ScriptedServer.replying("HTTP/1.1 200 OK\r\nServer: TinyRouter\r\nContent-Length: 23\r\n\r\n<title>MyRouter</title>"),
        )
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { ep ->
            when (ep.port) {
                443 -> RemappingSocket.SocketAction.ForwardToLoopback(brokenHttps.port)
                80 -> RemappingSocket.SocketAction.ForwardToLoopback(goodHttp.port)
                else -> RemappingSocket.SocketAction.Refuse
            }
        }

        val found = Prober(dialer = dialer).probe(listOf(addr("192.168.1.1"))).toList().single()

        assertEquals(listOf(443, 80), found.openPorts)
        assertEquals(RouterScheme.HTTP, found.preferredScheme)
        assertEquals(80, found.preferredPort)
        assertNull(found.tls)
        assertEquals("MyRouter", found.title)
        assertEquals("TinyRouter", found.serverHeader)
    }

    // ------------------------------------------------------------------ discover() + VPN lockdown

    @Test
    fun `discover emits State then VpnLockdown when bind fails under an active VPN`() = runBlocking {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
            bindFailure = IOException("EPERM: Operation not permitted"),
        )
        val lan = FakeDiscoveryLan(networks = listOf(wifi), vpnActive = true)
        val prober = Prober(dialer = LanDialer(lan))

        val events = prober.discover(Gateways(lan)).toList()

        assertTrue(events.first() is DiscoveryEvent.State)
        assertTrue((events.first() as DiscoveryEvent.State).networkState is NetworkState.Ready)
        assertTrue((events.first() as DiscoveryEvent.State).networkState.vpnPresent)
        assertEquals(1, events.count { it is DiscoveryEvent.VpnLockdown })
        assertEquals(0, events.count { it is DiscoveryEvent.Found })
    }

    // ------------------------------------------------------------------ Check connection

    @Test
    fun `checkConnection answers in N ms and does not stall when sibling port drops packets`() = runBlocking {
        val http = track(ScriptedServer.replying("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok"))
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi))) { ep ->
            when (ep.port) {
                80 -> RemappingSocket.SocketAction.ForwardToLoopback(http.port)
                else -> RemappingSocket.SocketAction.Stall() // :443 silently dropped
            }
        }

        val started = System.nanoTime()
        val result = Prober(dialer = dialer).checkConnection(
            savedAddress = "192.168.1.1",
            timeoutMillis = 3_000,
            graceMillis = 120L,
        )
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertTrue("expected Answered, got $result", result is ConnectionCheckResult.Answered)
        val answered = result as ConnectionCheckResult.Answered
        assertEquals("192.168.1.1", answered.address.hostAddress)
        assertEquals(listOf(80), answered.openPorts)
        assertEquals(RouterScheme.HTTP, answered.preferredScheme)
        assertTrue(answered.summary.matches(Regex("""answered in \d+ ms""")))
        assertTrue("grace window should prevent waiting 3s; took $elapsedMs ms", elapsedMs < 1_000L)
    }

    @Test
    fun `checkConnection resolves hostname via bound LAN network and classifies failures`() = runBlocking {
        val http = track(ScriptedServer.replying("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok"))
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
            dns = mapOf("mediarouter.home" to listOf(addr("192.168.1.250"))),
        )
        val lan = FakeDiscoveryLan(listOf(wifi))
        val dialer = remappingLanDialer(lan) { ep ->
            if (ep.address.hostAddress == "192.168.1.250" && ep.port == 443) {
                RemappingSocket.SocketAction.ForwardToLoopback(http.port)
            } else {
                RemappingSocket.SocketAction.Refuse
            }
        }
        val prober = Prober(dialer = dialer)

        // Hostname resolved through wlan0.
        val hostOk = prober.checkConnection("mediarouter.home")
        assertTrue(hostOk is ConnectionCheckResult.Answered)
        assertEquals("192.168.1.250", (hostOk as ConnectionCheckResult.Answered).address.hostAddress)
        assertEquals(listOf("mediarouter.home"), wifi.dnsLookups)

        // Refused host.
        val refused = prober.checkConnection("192.168.1.99")
        assertTrue(refused is ConnectionCheckResult.NotAnswering)
        assertEquals(UnreachableReason.REFUSED, (refused as ConnectionCheckResult.NotAnswering).reason)

        // Public IP rejected out-of-scope without dialing.
        val publicBlocked = prober.checkConnection("8.8.8.8")
        assertTrue(publicBlocked is ConnectionCheckResult.NotAnswering)
        assertEquals(UnreachableReason.OUT_OF_SCOPE, (publicBlocked as ConnectionCheckResult.NotAnswering).reason)

        // Non-http scheme rejected as invalid.
        val badScheme = prober.checkConnection("file:///etc/hosts")
        assertEquals(UnreachableReason.INVALID_ADDRESS, (badScheme as ConnectionCheckResult.NotAnswering).reason)

        // No LAN network.
        val noLanProber = Prober(dialer = LanDialer(FakeDiscoveryLan(emptyList())))
        val noLan = noLanProber.checkConnection("192.168.1.1")
        assertEquals(UnreachableReason.NO_LAN_NETWORK, (noLan as ConnectionCheckResult.NotAnswering).reason)
    }

    @Test
    fun `Prober refuses to dial non-private addresses passed directly to probe`() = runBlocking {
        val wifi = FakeDiscoveryNetwork(
            name = "wlan0",
            addresses = listOf(prefix("192.168.1.50/24")),
            gateways = listOf(addr("192.168.1.1")),
        )
        val attempts = CopyOnWriteArrayList<InetSocketAddress>()
        val dialer = remappingLanDialer(FakeDiscoveryLan(listOf(wifi)), attempts) {
            RemappingSocket.SocketAction.Refuse
        }

        val results = Prober(dialer = dialer).probe(
            listOf(addr("8.8.8.8"), addr("169.254.1.1"), addr("127.0.0.1")),
        ).toList()

        assertTrue(results.isEmpty())
        assertTrue("non-private addresses must never be dialed: $attempts", attempts.isEmpty())
    }
}
