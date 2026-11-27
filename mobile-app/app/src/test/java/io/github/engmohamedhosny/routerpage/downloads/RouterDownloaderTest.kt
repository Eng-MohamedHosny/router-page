package io.github.engmohamedhosny.routerpage.downloads

import io.github.engmohamedhosny.routerpage.mock.MockRouter
import io.github.engmohamedhosny.routerpage.mock.ScriptedServer
import io.github.engmohamedhosny.routerpage.net.FakeLan
import io.github.engmohamedhosny.routerpage.net.FakeNetwork
import io.github.engmohamedhosny.routerpage.net.LanDialer
import io.github.engmohamedhosny.routerpage.net.LoopbackSocket
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.DirectDialer
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import io.github.engmohamedhosny.routerpage.proxy.ProxyTimeouts
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.TlsLadder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RouterDownloaderTest {

    private val closeables = ArrayList<AutoCloseable>()

    @After
    fun tearDown() {
        closeables.forEach { runCatching { it.close() } }
    }

    private fun <T : AutoCloseable> track(resource: T): T = resource.also { closeables += it }

    private fun loopbackDownloader(
        maxBytes: Long = RouterDownloader.DEFAULT_MAX_BYTES,
        sharedLadder: TlsLadder? = null,
        timeouts: ProxyTimeouts = ProxyTimeouts(connectMillis = 2_000, readMillis = 5_000, rungMillis = 1_500),
    ): RouterDownloader {
        val scope = Scope(allowLoopback = true)
        return track(
            RouterDownloader(
                scope = scope,
                dialer = DirectDialer,
                sharedLadder = sharedLadder,
                timeouts = timeouts,
                maxBytes = maxBytes,
            ),
        )
    }

    // ------------------------------------------------------------------ MockRouter attachments (HTTP + legacy TLS)

    @Test
    fun `downloads GET attachment over plain HTTP with cookies, user-agent, and progress`() = runBlocking {
        val router = track(MockRouter())
        val downloader = loopbackDownloader()
        val out = ByteArrayOutputStream()
        val progress = CopyOnWriteArrayList<DownloadProgress>()

        val result = downloader.download(
            request = DownloadRequest(
                url = "http://127.0.0.1:${router.ports.http}/download",
                userAgent = "RouterPageTest/1.0",
                cookie = "SessionID=abc123; lang=ar",
            ),
            output = out,
            onProgress = { progress += it },
        )

        assertTrue("expected Success, got $result", result is DownloadResult.Success)
        val ok = result as DownloadResult.Success
        assertEquals(200, ok.statusCode)
        assertEquals(256L, ok.bytesWritten)
        assertEquals(256L, ok.contentLength)
        assertEquals("config.bin", ok.suggestedFilename)
        assertEquals("application/octet-stream", ok.contentType)

        // Exact binary fidelity for every byte 0x00..0xFF.
        val expected = MockRouter.ATTACHMENT.toByteArray(Charsets.ISO_8859_1)
        assertArrayEquals(expected, out.toByteArray())

        // Progress reached total.
        assertTrue(progress.isNotEmpty())
        assertEquals(256L, progress.last().bytesWritten)
        assertEquals(256L, progress.last().totalBytes)

        // MockRouter received Cookie and User-Agent headers.
        val recorded = router.requests.single()
        assertEquals("GET", recorded.method)
        assertEquals("/download", recorded.path)
        assertEquals("SessionID=abc123; lang=ar", recorded.headers.first("Cookie"))
        assertEquals("RouterPageTest/1.0", recorded.headers.first("User-Agent"))
    }

    @Test
    fun `downloads GET attachment over legacy TLS 1_0 blackhole and 3DES routers and shares rung cache`() = runBlocking {
        val router = track(MockRouter())
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        track(AutoCloseable { scheduler.shutdownNow() })
        val sharedLadder = TlsLadder(scheduler, rungTimeoutMillis = 1_500, dialer = DirectDialer)
        val downloader = loopbackDownloader(sharedLadder = sharedLadder)

        // 1. HTTPS front (TLS 1.3 blackhole -> TLS 1.0 + AES256-SHA + expired cert + no RFC 5746).
        val outHttps = ByteArrayOutputStream()
        val resHttps = downloader.download(
            request = DownloadRequest(url = "https://127.0.0.1:${router.ports.https}/download"),
            output = outHttps,
        )
        assertTrue("expected Success, got $resHttps", resHttps is DownloadResult.Success)
        assertEquals(0, router.blackholed.get())
        assertArrayEquals(MockRouter.ATTACHMENT.toByteArray(Charsets.ISO_8859_1), outHttps.toByteArray())
        assertEquals(1, sharedLadder.cachedRung(InetAddress.getByName("127.0.0.1"), router.ports.https))

        // 2. 3DES-only legacy TLS router.
        val out3Des = ByteArrayOutputStream()
        val res3Des = downloader.download(
            request = DownloadRequest(url = "https://127.0.0.1:${router.ports.tripleDes}/download"),
            output = out3Des,
        )
        assertTrue("expected Success over 3DES, got $res3Des", res3Des is DownloadResult.Success)
        assertArrayEquals(MockRouter.ATTACHMENT.toByteArray(Charsets.ISO_8859_1), out3Des.toByteArray())
    }

    @Test
    fun `dials and resolves through bound LanDialer network`() = runBlocking {
        val router = track(MockRouter())
        val wifi = FakeNetwork(
            name = "wlan0",
            prefix = "192.168.7.2/24",
            defaultV4 = true,
            names = mapOf("router.home" to "192.168.7.1"),
        )
        val dialer = LanDialer(FakeLan(listOf(wifi)), ::LoopbackSocket)
        val downloader = track(RouterDownloader(scope = Scope(dialer), dialer = dialer))

        val out = ByteArrayOutputStream()
        val result = downloader.download(
            request = DownloadRequest(url = "http://router.home:${router.ports.http}/download"),
            output = out,
        )

        assertTrue("expected Success, got $result", result is DownloadResult.Success)
        assertEquals(1, wifi.bound.size)
        assertEquals(listOf("router.home"), wifi.lookups.toList())
        assertArrayEquals(MockRouter.ATTACHMENT.toByteArray(Charsets.ISO_8859_1), out.toByteArray())
    }

    @Test
    fun `decodes chunked and EOF-delimited bodies cleanly`() = runBlocking {
        val router = track(MockRouter())
        val downloader = loopbackDownloader()

        val chunkedOut = ByteArrayOutputStream()
        val chunkedRes = downloader.download(
            DownloadRequest("http://127.0.0.1:${router.ports.http}/chunked"),
            chunkedOut,
        )
        assertTrue(chunkedRes is DownloadResult.Success)
        assertEquals("hello world", chunkedOut.toString(Charsets.ISO_8859_1.name()))

        val eofOut = ByteArrayOutputStream()
        val eofRes = downloader.download(
            DownloadRequest("http://127.0.0.1:${router.ports.http}/eof"),
            eofOut,
        )
        assertTrue(eofRes is DownloadResult.Success)
        assertEquals("<p>until close</p>", eofOut.toString(Charsets.ISO_8859_1.name()))
    }

    // ------------------------------------------------------------------ Redirects (never followed)

    @Test
    fun `never follows redirects and reports status and Location header`() = runBlocking {
        val router = track(MockRouter())
        val downloader = loopbackDownloader()
        val out = ByteArrayOutputStream()

        // MockRouter HTTP "/" answers 307 -> https://127.0.0.1:<https>/
        val res = downloader.download(
            DownloadRequest("http://127.0.0.1:${router.ports.http}/"),
            out,
        )

        assertTrue("expected Redirect, got $res", res is DownloadResult.Redirect)
        val redirect = res as DownloadResult.Redirect
        assertEquals(307, redirect.statusCode)
        assertEquals("https://127.0.0.1:${router.ports.https}/", redirect.location)
        assertEquals(0, out.size())
        // Exactly one request made (redirect was not followed).
        assertEquals(1, router.requests.size)

        // Also check 302 via ScriptedServer.
        val redirect302 = track(
            ScriptedServer.replying(
                "HTTP/1.1 302 Found\r\nLocation: /login.html\r\nContent-Length: 0\r\n\r\n",
            ),
        )
        val res302 = downloader.download(DownloadRequest("${redirect302.url}/backup.bin"), ByteArrayOutputStream())
        assertEquals(DownloadResult.Redirect(302, "/login.html"), res302)
        assertEquals(1, redirect302.connections)
    }

    // ------------------------------------------------------------------ 64 MB size cap

    @Test
    fun `enforces size cap on Content-Length, chunked, and EOF streams`() = runBlocking {
        val limit = 1024L

        // 1. Declared Content-Length > cap -> rejected before writing a single byte.
        val declaredTooLarge = track(
            ScriptedServer.replying(
                "HTTP/1.1 200 OK\r\nContent-Length: 2048\r\n\r\n" + "x".repeat(2048),
            ),
        )
        val out1 = ByteArrayOutputStream()
        val res1 = loopbackDownloader(maxBytes = limit).download(DownloadRequest("${declaredTooLarge.url}/a"), out1)
        assertEquals(DownloadResult.SizeLimitExceeded(limit, 0L, 2048L), res1)
        assertEquals(0, out1.size())

        // 2. Chunked stream > cap -> stops without writing past cap.
        val chunkedTooLarge = track(
            ScriptedServer { input, output ->
                head(input)
                val body = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
                    "200\r\n" + "a".repeat(512) + "\r\n" +
                    "300\r\n" + "b".repeat(768) + "\r\n" +
                    "0\r\n\r\n"
                output.write(body.toByteArray(Charsets.ISO_8859_1))
                output.flush()
            },
        )
        val out2 = ByteArrayOutputStream()
        val res2 = loopbackDownloader(maxBytes = limit).download(DownloadRequest("${chunkedTooLarge.url}/b"), out2)
        assertTrue("expected SizeLimitExceeded, got $res2", res2 is DownloadResult.SizeLimitExceeded)
        assertTrue("must never write beyond limit, wrote ${out2.size()}", out2.size() <= limit)

        // 3. EOF-delimited stream > cap -> stops without writing past cap.
        val eofTooLarge = track(
            ScriptedServer { input, output ->
                head(input)
                output.write("HTTP/1.0 200 OK\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                val chunk = ByteArray(512) { 'z'.code.toByte() }
                runCatching {
                    repeat(6) {
                        output.write(chunk)
                        output.flush()
                    }
                }
            },
        )
        val out3 = ByteArrayOutputStream()
        val res3 = loopbackDownloader(maxBytes = limit).download(DownloadRequest("${eofTooLarge.url}/c"), out3)
        assertTrue("expected SizeLimitExceeded, got $res3", res3 is DownloadResult.SizeLimitExceeded)
        assertTrue("must never write beyond limit, wrote ${out3.size()}", out3.size() <= limit)
    }

    // ------------------------------------------------------------------ Cancellation

    @Test
    fun `DownloadCancellation cancels mid-stream immediately`() = runBlocking {
        val firstChunkSent = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val slowServer = track(
            ScriptedServer { input, output ->
                head(input)
                output.write("HTTP/1.1 200 OK\r\nContent-Length: 100000\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                output.write(ByteArray(512) { 0x41 })
                output.flush()
                firstChunkSent.countDown()
                releaseServer.await(10, TimeUnit.SECONDS)
            },
        )
        val downloader = loopbackDownloader(timeouts = ProxyTimeouts(connectMillis = 2_000, readMillis = 10_000))
        val cancellation = DownloadCancellation()
        val out = ByteArrayOutputStream()
        val firstProgress = CountDownLatch(1)

        val started = System.nanoTime()
        var result: DownloadResult? = null
        val job = launch(Dispatchers.Default) {
            result = downloader.download(
                request = DownloadRequest("${slowServer.url}/slow.bin"),
                output = out,
                onProgress = { firstProgress.countDown() },
                cancellation = cancellation,
            )
        }

        assertTrue(withContext(Dispatchers.IO) { firstChunkSent.await(2, TimeUnit.SECONDS) })
        assertTrue(withContext(Dispatchers.IO) { firstProgress.await(2, TimeUnit.SECONDS) })
        cancellation.cancel()
        job.join()
        releaseServer.countDown()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertTrue("expected Cancelled, got $result", result is DownloadResult.Cancelled)
        assertEquals(512L, (result as DownloadResult.Cancelled).bytesWritten)
        assertTrue("cancellation should abort immediately, took $elapsedMs ms", elapsedMs < 2_000L)
    }

    @Test
    fun `cancelling coroutine aborts stalled download immediately`() = runBlocking {
        val server = track(ScriptedServer.silent())
        val downloader = loopbackDownloader(timeouts = ProxyTimeouts(connectMillis = 2_000, readMillis = 15_000))
        val started = System.nanoTime()
        var caughtCancel = false

        val job = launch(Dispatchers.Default) {
            try {
                downloader.download(DownloadRequest("${server.url}/hang"), ByteArrayOutputStream())
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        // Wait until the server has accepted the connection.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (server.connections == 0 && System.nanoTime() < deadline) {
            Thread.sleep(20)
        }
        job.cancel()
        job.join()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertTrue("coroutine should have observed CancellationException", caughtCancel)
        assertTrue("expected prompt cancel, took $elapsedMs ms", elapsedMs < 2_000L)
    }

    // ------------------------------------------------------------------ Out-of-scope & error handling

    @Test
    fun `refuses out-of-scope targets without dialing and rejects non-http schemes`() = runBlocking {
        val dials = AtomicInteger(0)
        val countingDialer = object : Dialer {
            override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket {
                dials.incrementAndGet()
                error("should never dial out-of-scope address $address")
            }
        }
        val rebindingResolver = HostResolver { host ->
            when (host) {
                "rebind.test" -> listOf(InetAddress.getByName("192.168.1.1"), InetAddress.getByName("93.184.216.34"))
                else -> listOf(InetAddress.getByName(host))
            }
        }
        val downloader = track(
            RouterDownloader(
                scope = Scope(resolver = rebindingResolver, allowLoopback = false),
                dialer = countingDialer,
            ),
        )

        for (blocked in listOf(
            "http://8.8.8.8/config.bin",
            "https://169.254.1.1/config.bin",
            "http://[fe80::1]/config.bin",
            "http://127.0.0.1:8080/config.bin",
            "http://rebind.test/config.bin",
        )) {
            val res = downloader.download(DownloadRequest(blocked), ByteArrayOutputStream())
            assertTrue("expected Failed for $blocked, got $res", res is DownloadResult.Failed)
            assertEquals(ProxyError.OUT_OF_SCOPE, (res as DownloadResult.Failed).error)
        }
        assertEquals(0, dials.get())

        for (invalid in listOf(
            "blob:https://192.168.1.1/abc",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "intent://192.168.1.1/#Intent;end",
            "http://192.168.1.1/a\r\nX-Injected: 1",
        )) {
            val res = downloader.download(DownloadRequest(invalid), ByteArrayOutputStream())
            assertTrue("expected InvalidUrl for $invalid, got $res", res is DownloadResult.InvalidUrl)
        }
        assertEquals(0, dials.get())
    }

    @Test
    fun `reports HTTP errors, bad framing, router 407, and storage write failures`() = runBlocking {
        val router = track(MockRouter())
        val downloader = loopbackDownloader()

        val notFound = downloader.download(DownloadRequest("http://127.0.0.1:${router.ports.http}/missing"), ByteArrayOutputStream())
        assertTrue(notFound is DownloadResult.HttpError)
        assertEquals(404, (notFound as DownloadResult.HttpError).statusCode)

        val badLen = downloader.download(DownloadRequest("http://127.0.0.1:${router.ports.http}/bad-length"), ByteArrayOutputStream())
        assertTrue(badLen is DownloadResult.Failed)
        assertEquals(ProxyError.BAD_RESPONSE, (badLen as DownloadResult.Failed).error)

        val router407 = track(ScriptedServer.replying("HTTP/1.1 407 Proxy Auth\r\nContent-Length: 0\r\n\r\n"))
        val res407 = downloader.download(DownloadRequest("${router407.url}/a"), ByteArrayOutputStream())
        assertTrue(res407 is DownloadResult.Failed)
        assertEquals(ProxyError.BAD_RESPONSE, (res407 as DownloadResult.Failed).error)

        val brokenOutput = object : OutputStream() {
            override fun write(b: Int) = throw IOException("ENOSPC: disk full")
            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("ENOSPC: disk full")
        }
        val storageFail = downloader.download(DownloadRequest("http://127.0.0.1:${router.ports.http}/download"), brokenOutput)
        assertTrue("expected StorageError, got $storageFail", storageFail is DownloadResult.StorageError)
        assertNotNull((storageFail as DownloadResult.StorageError).detail)
    }
}
