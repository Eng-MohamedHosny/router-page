package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.mock.MockPorts
import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.DirectDialer
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.TlsLadder
import io.github.engmohamedhosny.routerpage.signin.VirtualDispatcher
import io.github.engmohamedhosny.routerpage.web.RouterError
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpsFallbackTest {

    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val scheduler = Executors.newScheduledThreadPool(1)

    /** Dials directly and records every socket it opens. */
    private fun trackingDialer(opened: MutableList<Socket>) = object : Dialer {
        override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket =
            DirectDialer.connect(address, port, timeoutMillis) { s ->
                opened += s
                onSocket(s)
            }
    }
    private val closeables = ArrayList<AutoCloseable>()

    @After
    fun tearDown() {
        closeables.forEach { runCatching { it.close() } }
        scheduler.shutdownNow()
    }

    private fun badResponse(netError: String? = "net::ERR_CONTENT_LENGTH_MISMATCH") =
        RouterError("bad-response", "malformed", netError)

    private fun testScope(allowLoopback: Boolean = true) = Scope(
        resolver = HostResolver { host ->
            if (host == "127.0.0.1" || host == "router.local") listOf(loopback)
            else listOf(InetAddress.getByName(host))
        },
        allowLoopback = allowLoopback,
    )

    // ------------------------------------------------------------------ pure decision logic

    @Test
    fun `eligible GET http URLs with default or port 80 and bad-response produce https candidate`() {
        val c1 = HttpsFallback.candidate(
            url = "http://192.168.1.1/index.html?tab=wan&x=1#top",
            method = "GET",
            error = badResponse(),
            attempted = false,
        )
        assertEquals(
            HttpsFallbackCandidate("192.168.1.1", "https://192.168.1.1/index.html?tab=wan&x=1#top"),
            c1,
        )

        val c2 = HttpsFallback.candidate(
            url = "HTTP://192.168.1.1:80/login",
            method = "get",
            error = badResponse(null),
            attempted = false,
        )
        assertEquals(
            HttpsFallbackCandidate("192.168.1.1", "https://192.168.1.1/login"),
            c2,
        )

        val c3 = HttpsFallback.candidate(
            url = "http://[fd00::1]:80/status?p=2",
            method = "GET",
            error = badResponse(),
            attempted = false,
        )
        assertEquals(
            HttpsFallbackCandidate("fd00::1", "https://[fd00::1]/status?p=2"),
            c3,
        )

        val c4 = HttpsFallback.candidate(
            url = "http://router.local",
            method = "GET",
            error = badResponse(),
            attempted = false,
        )
        assertEquals(
            HttpsFallbackCandidate("router.local", "https://router.local"),
            c4,
        )
    }

    @Test
    fun `all RouterError broken-response net error names qualify for fallback`() {
        val names = listOf(
            "net::ERR_CONTENT_LENGTH_MISMATCH",
            "net::ERR_INCOMPLETE_CHUNKED_ENCODING",
            "net::ERR_INVALID_CHUNKED_ENCODING",
            "net::ERR_INVALID_HTTP_RESPONSE",
            "net::ERR_INVALID_RESPONSE",
            "net::ERR_EMPTY_RESPONSE",
            "net::ERR_RESPONSE_HEADERS_TRUNCATED",
            "net::ERR_RESPONSE_HEADERS_TOO_BIG",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_LENGTH",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION",
            "net::ERR_RESPONSE_HEADERS_MULTIPLE_LOCATION",
            "net::ERR_CONTENT_DECODING_FAILED",
        )
        for (name in names) {
            val mapped = RouterError.resolveMainFrameLoadError(-7, name) { null }
            val candidate = HttpsFallback.candidate("http://192.168.1.1/", "GET", mapped, attempted = false)
            assertNotNull("expected fallback candidate for $name", candidate)
            assertEquals("https://192.168.1.1/", candidate!!.httpsUrl)
        }
    }

    @Test
    fun `non-GET methods, non-http schemes, explicit non-80 ports, other errors, and repeat attempts are rejected`() {
        val url = "http://192.168.1.1/index.html"
        val err = badResponse()

        for (method in listOf("POST", "PUT", "DELETE", "HEAD", "PATCH", "OPTIONS", "", null)) {
            assertNull("method=$method must not fallback", HttpsFallback.candidate(url, method, err, false))
        }

        for (otherUrl in listOf(
            "https://192.168.1.1/index.html",
            "https://192.168.1.1:443/",
            "about:blank",
            "chrome-error://chromewebdata/",
            "file:///etc/hosts",
            "http://192.168.1.1:8080/index.html",
            "http://192.168.1.1:443/index.html",
            "http://192.168.1.1:81/",
            "http://[fd00::1]:8080/status",
            "http://user:pass@192.168.1.1/",
            "http://192.168.1.1\\evil",
            "http://",
        )) {
            assertNull("url=$otherUrl must not fallback", HttpsFallback.candidate(otherUrl, "GET", err, false))
        }

        for (code in listOf("unreachable", "timeout", "dns", "tls-handshake", "io-error", "out-of-scope", "vpn-lockdown")) {
            assertNull(
                "code=$code must not fallback",
                HttpsFallback.candidate(url, "GET", RouterError(code, "err"), false),
            )
        }

        assertNull("already attempted must not fallback", HttpsFallback.candidate(url, "GET", err, attempted = true))
    }

    // ------------------------------------------------------------------ active TLS probe

    @Test
    fun `probe succeeds against 127_0_0_1 legacy TLS server, warms shared ladder, and closes socket`() = runBlocking {
        val router = MockRouter(MockPorts()).also { closeables += it }
        val openedSockets = CopyOnWriteArrayList<Socket>()
        val trackingDialer = trackingDialer(openedSockets)
        val sharedLadder = TlsLadder(scheduler, rungTimeoutMillis = 1500)
        val prober = HttpsFallbackProber(
            scope = testScope(),
            dialer = trackingDialer,
            sharedLadder = sharedLadder,
            port = router.ports.tls,
            timeoutMillis = 3_000L,
            rungTimeoutMillis = 1_500,
            scheduler = scheduler,
        )

        val ok = prober.probe("127.0.0.1")

        assertTrue("expected TLS 1.0 router to negotiate", ok)
        assertEquals(1, sharedLadder.cachedRung(loopback, router.ports.tls))
        assertTrue("at least one socket must have been opened", openedSockets.isNotEmpty())
        assertTrue("every probe socket must be closed afterwards", openedSockets.all { it.isClosed })
    }

    @Test
    fun `probe steps down TlsLadder when rung 1 is silently dropped`() = runBlocking {
        val router = MockRouter(MockPorts(), { it.legacyVersion > 0x0301 }).also { closeables += it }
        val openedSockets = CopyOnWriteArrayList<Socket>()
        val trackingDialer = trackingDialer(openedSockets)
        val sharedLadder = TlsLadder(scheduler, rungTimeoutMillis = 1500)
        val prober = HttpsFallbackProber(
            scope = testScope(),
            dialer = trackingDialer,
            sharedLadder = sharedLadder,
            port = router.ports.https,
            timeoutMillis = 3_000L,
            rungTimeoutMillis = 500,
            scheduler = scheduler,
        )

        val ok = prober.probe("127.0.0.1")

        assertTrue("expected ladder step-down to rung 2 to succeed", ok)
        assertEquals(2, sharedLadder.cachedRung(loopback, router.ports.https))
        assertTrue("every opened socket must be closed", openedSockets.all { it.isClosed })
    }

    @Test
    fun `probe fails promptly on a closed port even if shared ladder has a cached rung`() = runBlocking {
        val closedPort = ServerSocket(0, 1, loopback).use { it.localPort }
        val sharedLadder = TlsLadder(scheduler, rungTimeoutMillis = 1500).apply {
            remember(loopback, closedPort, 1)
        }
        val openedSockets = CopyOnWriteArrayList<Socket>()
        val trackingDialer = trackingDialer(openedSockets)
        val prober = HttpsFallbackProber(
            scope = testScope(),
            dialer = trackingDialer,
            sharedLadder = sharedLadder,
            port = closedPort,
            timeoutMillis = 3_000L,
            scheduler = scheduler,
        )

        val ok = prober.probe("127.0.0.1")

        assertFalse("closed port must not succeed", ok)
        assertTrue("every opened socket must be closed", openedSockets.all { it.isClosed })
    }

    @Test
    fun `probe respects bounded timeout on a silent port and closes socket`() = runBlocking {
        val server = ServerSocket(0, 5, loopback).also { closeables += it }
        val accepted = CopyOnWriteArrayList<Socket>()
        thread(isDaemon = true) {
            while (!server.isClosed) {
                runCatching {
                    val s = server.accept()
                    accepted += s
                    // Read ClientHello and stay silent forever.
                    s.getInputStream().read(ByteArray(4096))
                }
            }
        }
        closeables += AutoCloseable { accepted.forEach { runCatching { it.close() } } }

        val openedSockets = CopyOnWriteArrayList<Socket>()
        val trackingDialer = trackingDialer(openedSockets)
        val prober = HttpsFallbackProber(
            scope = testScope(),
            dialer = trackingDialer,
            port = server.localPort,
            timeoutMillis = 350L,
            rungTimeoutMillis = 350,
            scheduler = scheduler,
        )

        val started = System.nanoTime()
        val ok = prober.probe("127.0.0.1")
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertFalse("silent port must fail", ok)
        assertTrue("probe should be bounded near timeout (was ${elapsedMs}ms)", elapsedMs < 2_000L)
        assertTrue("every opened socket must be closed", openedSockets.all { it.isClosed })
    }

    @Test
    fun `probe refuses out-of-scope public host without dialing`() = runBlocking {
        var dialed = false
        val prober = HttpsFallbackProber(
            scope = testScope(allowLoopback = true),
            dialer = object : Dialer {
                override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket {
                    dialed = true
                    error("should not dial")
                }
            },
            scheduler = scheduler,
        )

        assertFalse(prober.probe("8.8.8.8"))
        assertFalse(dialed)
    }

    @Test
    fun `cancelling probe coroutine closes in-flight socket immediately`() = runBlocking {
        val server = ServerSocket(0, 5, loopback).also { closeables += it }
        val connectedLatch = CountDownLatch(1)
        val accepted = CopyOnWriteArrayList<Socket>()
        thread(isDaemon = true) {
            while (!server.isClosed) {
                runCatching {
                    val s = server.accept()
                    accepted += s
                    connectedLatch.countDown()
                    s.getInputStream().read(ByteArray(4096))
                }
            }
        }
        closeables += AutoCloseable { accepted.forEach { runCatching { it.close() } } }

        val openedSockets = CopyOnWriteArrayList<Socket>()
        val trackingDialer = trackingDialer(openedSockets)
        val prober = HttpsFallbackProber(
            scope = testScope(),
            dialer = trackingDialer,
            port = server.localPort,
            timeoutMillis = 3_000L,
            rungTimeoutMillis = 3_000,
            scheduler = scheduler,
        )

        val job = launch(Dispatchers.Default) {
            prober.probe("127.0.0.1")
        }
        assertTrue("server should accept probe connection", connectedLatch.await(2, TimeUnit.SECONDS))
        job.cancel()
        job.join()

        assertTrue("in-flight socket must be closed on cancel", openedSockets.isNotEmpty() && openedSockets.all { it.isClosed })
    }

    // ------------------------------------------------------------------ session state machine

    @Test
    fun `while probing, pageError stays null and finish reveal is suppressed until https loads`() {
        val dispatcher = VirtualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val probeResult = CompletableDeferred<Boolean>()
            val events = ArrayList<String>()
            val controller = HttpsFallbackController(
                scope = scope,
                probe = { probeResult.await() },
                logEvent = events::add,
            )

            var pageError: RouterError? = null
            var revealed = false
            var everLoaded = false
            var fallbackLoadedUrl: String? = null
            val httpUrl = "http://192.168.1.1/status?p=1"

            fun handleError(url: String, method: String?, err: RouterError) {
                val deferred = controller.onMainFrameError(
                    url = url,
                    method = method,
                    error = err,
                    onFallbackReady = { httpsUrl -> fallbackLoadedUrl = httpsUrl },
                    onFallbackFailed = { pageError = err },
                )
                if (!deferred) pageError = err
            }

            fun handleFinished(url: String) {
                if (controller.shouldSuppressFinish(url)) return
                if (pageError == null) {
                    everLoaded = true
                    revealed = true
                }
            }

            handleError(httpUrl, "GET", badResponse())
            dispatcher.run()

            // Probe is in flight: pageError stays null, error-page finish does not reveal.
            assertTrue(controller.isProbing)
            assertNull(pageError)
            assertNull(fallbackLoadedUrl)
            handleFinished(httpUrl)
            handleFinished("chrome-error://chromewebdata/")
            assertFalse("error page must not reveal while probing", revealed)
            assertFalse("error page must not set everLoaded while probing", everLoaded)

            // Duplicate error callback for the same URL during probe stays deferred.
            handleError(httpUrl, "GET", badResponse())
            assertNull(pageError)
            assertEquals(listOf(HttpsFallback.EVENT_TRIED), events)

            // Probe negotiates TLS: loads https URL, pageError still null.
            probeResult.complete(true)
            dispatcher.run()

            assertFalse(controller.isProbing)
            assertNull(pageError)
            assertEquals("https://192.168.1.1/status?p=1", fallbackLoadedUrl)
            assertEquals(listOf(HttpsFallback.EVENT_TRIED, HttpsFallback.EVENT_OK), events)

            // Stale onPageFinished from the failed HTTP error page right after fallback load is still suppressed.
            handleFinished(httpUrl)
            assertFalse("stale error-page finish must not reveal", revealed)
            assertFalse(everLoaded)

            // Once the HTTPS page starts and finishes, it reveals cleanly.
            controller.onNavigationStarted("https://192.168.1.1/status?p=1")
            handleFinished("https://192.168.1.1/status?p=1")
            assertTrue(revealed)
            assertTrue(everLoaded)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `when probe fails, original error is shown and second bad-response in same open skips probe`() {
        val dispatcher = VirtualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            var probeCalls = 0
            val events = ArrayList<String>()
            val probeResult = CompletableDeferred<Boolean>()
            val controller = HttpsFallbackController(
                scope = scope,
                probe = {
                    probeCalls++
                    probeResult.await()
                },
                logEvent = events::add,
            )

            val shownErrors = ArrayList<RouterError>()
            val fallbackLoads = ArrayList<String>()

            fun deliver(url: String, err: RouterError) {
                val deferred = controller.onMainFrameError(
                    url = url,
                    method = "GET",
                    error = err,
                    onFallbackReady = fallbackLoads::add,
                    onFallbackFailed = { shownErrors += err },
                )
                if (!deferred) shownErrors += err
            }

            val firstErr = badResponse()
            deliver("http://192.168.1.1/", firstErr)
            dispatcher.run()
            assertTrue(shownErrors.isEmpty())
            assertEquals(1, probeCalls)

            probeResult.complete(false)
            dispatcher.run()
            assertEquals(listOf(firstErr), shownErrors)
            assertTrue(fallbackLoads.isEmpty())
            assertEquals(listOf(HttpsFallback.EVENT_TRIED, HttpsFallback.EVENT_SKIPPED), events)

            // Second bad-response in the same open: one-attempt rule -> immediate error, no probe.
            val secondErr = badResponse("net::ERR_EMPTY_RESPONSE")
            deliver("http://192.168.1.1/other", secondErr)
            dispatcher.run()
            assertEquals(listOf(firstErr, secondErr), shownErrors)
            assertEquals(1, probeCalls)

            // After reset() (a new open), fallback is armed again.
            controller.reset()
            val thirdDeferred = controller.onMainFrameError(
                url = "http://192.168.1.1/",
                method = "GET",
                error = firstErr,
                onFallbackReady = fallbackLoads::add,
                onFallbackFailed = { shownErrors += firstErr },
            )
            assertTrue("reset() must re-arm one-time fallback for a new open", thirdDeferred)
            controller.cancelProbe()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `one-attempt rule shows error immediately on https failure or later http bad-response`() {
        val dispatcher = VirtualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            var probeCalls = 0
            val controller = HttpsFallbackController(
                scope = scope,
                probe = {
                    probeCalls++
                    true
                },
                logEvent = {},
            )

            val fallbackLoads = ArrayList<String>()
            val shownErrors = ArrayList<RouterError>()

            fun deliver(url: String, err: RouterError) {
                val deferred = controller.onMainFrameError(
                    url = url,
                    method = "GET",
                    error = err,
                    onFallbackReady = fallbackLoads::add,
                    onFallbackFailed = { shownErrors += err },
                )
                if (!deferred) shownErrors += err
            }

            deliver("http://192.168.1.1/", badResponse())
            dispatcher.run()
            assertEquals(listOf("https://192.168.1.1/"), fallbackLoads)
            assertEquals(1, probeCalls)

            // Failure on the https fallback page shows error immediately.
            val httpsErr = RouterError("tls-handshake", "tls failed")
            deliver("https://192.168.1.1/", httpsErr)
            assertEquals(listOf(httpsErr), shownErrors)
            assertEquals(1, probeCalls)

            // Another http bad-response in the same open also shows error immediately.
            val secondHttpErr = badResponse()
            deliver("http://192.168.1.1/next", secondHttpErr)
            assertEquals(listOf(httpsErr, secondHttpErr), shownErrors)
            assertEquals(1, probeCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `reload and open cancel in-flight probe without loading https or showing error`() {
        val dispatcher = VirtualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            var probeCancelled = false
            val gate = CompletableDeferred<Boolean>()
            val controller = HttpsFallbackController(
                scope = scope,
                probe = {
                    try {
                        gate.await()
                    } finally {
                        probeCancelled = true
                    }
                },
                logEvent = {},
            )

            var fallbackCalled = false
            var errorShown = false
            controller.onMainFrameError(
                url = "http://192.168.1.1/",
                method = "GET",
                error = badResponse(),
                onFallbackReady = { fallbackCalled = true },
                onFallbackFailed = { errorShown = true },
            )
            dispatcher.run()
            assertTrue(controller.isProbing)

            // Simulate reload() / loadAgain() / suspendPage() -> cancelProbe().
            controller.cancelProbe()
            gate.complete(true)
            dispatcher.run()

            assertFalse(controller.isProbing)
            assertTrue(probeCancelled)
            assertFalse(fallbackCalled)
            assertFalse(errorShown)

            // Simulate open() -> reset() cancelling another in-flight probe.
            controller.reset()
            val gate2 = CompletableDeferred<Boolean>()
            var secondProbeCancelled = false
            val controller2 = HttpsFallbackController(
                scope = scope,
                probe = {
                    try {
                        gate2.await()
                    } finally {
                        secondProbeCancelled = true
                    }
                },
                logEvent = {},
            )
            controller2.onMainFrameError(
                url = "http://192.168.1.1/",
                method = "GET",
                error = badResponse(),
                onFallbackReady = { fallbackCalled = true },
                onFallbackFailed = { errorShown = true },
            )
            dispatcher.run()
            assertTrue(controller2.isProbing)

            controller2.reset()
            gate2.complete(false)
            dispatcher.run()

            assertFalse(controller2.isProbing)
            assertTrue(secondProbeCancelled)
            assertFalse(fallbackCalled)
            assertFalse(errorShown)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `coarse fallback log codes pass release redaction without host or IP`() {
        val codes = listOf(
            HttpsFallback.EVENT_TRIED,
            HttpsFallback.EVENT_OK,
            HttpsFallback.EVENT_SKIPPED,
        )
        for (code in codes) {
            assertEquals(code, RpLog.formatEvent(code, null, isDebug = false))
            assertEquals(code, RpLog.formatEvent(code, null, isDebug = true))
        }
    }
}
