package io.github.engmohamedhosny.routerpage.downloads

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
class BlobDownloadProtocolTest {

    private class FakeBlobPort : BlobPort {
        val sent = CopyOnWriteArrayList<String>()
        var closed = false

        override fun send(message: String) {
            sent += message
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `generated document-start script enforces main-frame, nonce handshake, and blob hooks`() {
        val nonce = BlobDownloadProtocol.newNonce()
        assertEquals(32, nonce.length)
        val js = BlobDownloadProtocol.script(nonce, maxBytes = 32L * 1024L * 1024L, chunkBytes = 256 * 1024)

        assertTrue(js.contains("if (window !== window.top) return;"))
        assertTrue(js.contains("var NONCE = '$nonce';"))
        assertTrue(js.contains("var MAX_BYTES = 33554432;"))
        assertTrue(js.contains("var CHUNK_BYTES = 262144;"))
        assertTrue(js.contains("e.source !== null || e.data !== NONCE || !e.ports || e.ports.length !== 1"))
        assertTrue(js.contains("stop.call(e);"))
        assertTrue(js.contains("URL.createObjectURL"))
        assertTrue(js.contains("HTMLAnchorElement.prototype.click"))
        assertFalse(js.contains("__NONCE__"))
    }

    @Test
    fun `streams multi-chunk blob to OutputStream with lock-step acks and progress`() = runBlocking {
        val port = FakeBlobPort()
        var receivedOffer: BlobOffer? = null
        val coordinator = BlobTransferCoordinator(
            port = port,
            onOffer = { receivedOffer = it },
            maxBytes = 1024L,
        )

        coordinator.onMessage("""{"type":"ready"}""")
        assertTrue(coordinator.isReady)

        val part0 = ByteArray(128) { it.toByte() }
        val part1 = ByteArray(128) { (it + 128).toByte() }
        coordinator.onMessage("""{"type":"offer","id":"b1","filename":"../../router_backup","mimeType":"application/octet-stream","size":256}""")

        val offer = requireNotNull(receivedOffer)
        assertEquals("router_backup.bin", offer.suggestedFilename)
        assertEquals("application/octet-stream", offer.mimeType)
        assertEquals(256L, offer.sizeBytes)

        val out = ByteArrayOutputStream()
        val progress = CopyOnWriteArrayList<DownloadProgress>()
        val deferred = async(Dispatchers.Default) { offer.accept(out, onProgress = { progress += it }) }

        // Wait briefly for accept message to be sent.
        waitUntil { port.sent.any { it.contains(""""type":"accept"""") } }
        assertEquals(BlobDownloadProtocol.acceptMessage("b1"), port.sent.first())

        coordinator.onMessage("""{"type":"chunk","id":"b1","seq":0,"data":"${Base64.Default.encode(part0)}"}""")
        waitUntil { port.sent.contains(BlobDownloadProtocol.ackMessage("b1", 0)) }

        coordinator.onMessage("""{"type":"chunk","id":"b1","seq":1,"data":"${Base64.Default.encode(part1)}"}""")
        waitUntil { port.sent.contains(BlobDownloadProtocol.ackMessage("b1", 1)) }

        coordinator.onMessage("""{"type":"end","id":"b1","totalBytes":256}""")

        val result = deferred.await()
        assertEquals(BlobDownloadResult.Success(256L), result)
        assertArrayEquals(part0 + part1, out.toByteArray())
        assertEquals(listOf(128L, 256L), progress.map { it.bytesWritten })
    }

    @Test
    fun `enforces 32 MB cap both on offer and mid-stream when page lies about size`() = runBlocking {
        val port = FakeBlobPort()
        val rejected = CopyOnWriteArrayList<Pair<String, Long?>>()
        var offered: BlobOffer? = null
        val coordinator = BlobTransferCoordinator(
            port = port,
            onOffer = { offered = it },
            onRejected = { reason, size -> rejected += reason to size },
            maxBytes = 100L,
        )

        // 1. Announced size exceeds cap -> cancelled immediately, never offered.
        coordinator.onMessage("""{"type":"offer","id":"b1","filename":"huge.bin","mimeType":"application/octet-stream","size":101}""")
        assertEquals(null, offered)
        assertEquals(listOf("too-large" to 101L), rejected.toList())
        assertEquals(listOf(BlobDownloadProtocol.cancelMessage("b1")), port.sent.toList())

        // 2. Page announces 50 bytes, then streams 120 bytes -> Kotlin aborts mid-stream.
        port.sent.clear()
        coordinator.onMessage("""{"type":"offer","id":"b2","filename":"sneaky.bin","mimeType":"application/octet-stream","size":50}""")
        val offer = requireNotNull(offered)
        val out = ByteArrayOutputStream()
        val deferred = async(Dispatchers.Default) { offer.accept(out) }
        waitUntil { port.sent.contains(BlobDownloadProtocol.acceptMessage("b2")) }

        val chunk60 = Base64.Default.encode(ByteArray(60) { 1 })
        coordinator.onMessage("""{"type":"chunk","id":"b2","seq":0,"data":"$chunk60"}""")
        waitUntil { port.sent.contains(BlobDownloadProtocol.ackMessage("b2", 0)) }
        coordinator.onMessage("""{"type":"chunk","id":"b2","seq":1,"data":"$chunk60"}""")

        val result = deferred.await()
        assertEquals(BlobDownloadResult.SizeLimitExceeded(100L, 120L), result)
        assertEquals(60, out.size())
        assertTrue(port.sent.contains(BlobDownloadProtocol.cancelMessage("b2")))
    }

    @Test
    fun `supports cancelling an offer before or during streaming and rejects concurrent offers`() = runBlocking {
        val port = FakeBlobPort()
        val offers = CopyOnWriteArrayList<BlobOffer>()
        val rejected = CopyOnWriteArrayList<String>()
        val coordinator = BlobTransferCoordinator(
            port = port,
            onOffer = { offers += it },
            onRejected = { reason, _ -> rejected += reason },
        )

        // Offer 1 arrives; offer 2 while offer 1 is active is rejected as busy.
        coordinator.onMessage("""{"type":"offer","id":"b1","filename":"a.bin","mimeType":"","size":10}""")
        coordinator.onMessage("""{"type":"offer","id":"b2","filename":"b.bin","mimeType":"","size":10}""")
        assertEquals(1, offers.size)
        assertEquals(listOf("busy"), rejected.toList())
        assertTrue(port.sent.contains(BlobDownloadProtocol.cancelMessage("b2")))

        // Decline offer 1 before accept.
        offers.single().cancel()
        assertTrue(port.sent.contains(BlobDownloadProtocol.cancelMessage("b1")))

        // Offer 3 can now proceed and be cancelled mid-stream.
        coordinator.onMessage("""{"type":"offer","id":"b3","filename":"c.bin","mimeType":"","size":100}""")
        val offer3 = offers.last()
        assertNotNull(offer3)
        val cancel = DownloadCancellation()
        val deferred = async(Dispatchers.Default) { offer3.accept(ByteArrayOutputStream(), cancellation = cancel) }
        waitUntil { port.sent.contains(BlobDownloadProtocol.acceptMessage("b3")) }
        cancel.cancel()

        val res = deferred.await()
        assertEquals(BlobDownloadResult.Cancelled(0L), res)
        assertTrue(port.sent.contains(BlobDownloadProtocol.cancelMessage("b3")))
    }

    @Test
    fun `rejects out-of-order chunks and invalid base64`() = runBlocking {
        val port = FakeBlobPort()
        var offer: BlobOffer? = null
        val coordinator = BlobTransferCoordinator(port = port, onOffer = { offer = it })

        coordinator.onMessage("""{"type":"offer","id":"b1","filename":"a.bin","mimeType":"","size":10}""")
        val first = async(Dispatchers.Default) { offer!!.accept(ByteArrayOutputStream()) }
        waitUntil { port.sent.contains(BlobDownloadProtocol.acceptMessage("b1")) }
        coordinator.onMessage("""{"type":"chunk","id":"b1","seq":2,"data":"AAAA"}""")
        val res1 = first.await()
        assertTrue("expected Failed, got $res1", res1 is BlobDownloadResult.Failed)

        coordinator.onMessage("""{"type":"offer","id":"b2","filename":"b.bin","mimeType":"","size":10}""")
        val second = async(Dispatchers.Default) { offer!!.accept(ByteArrayOutputStream()) }
        waitUntil { port.sent.contains(BlobDownloadProtocol.acceptMessage("b2")) }
        coordinator.onMessage("""{"type":"chunk","id":"b2","seq":0,"data":"!!!not-base64!!!"}""")
        val res2 = second.await()
        assertTrue("expected Failed, got $res2", res2 is BlobDownloadResult.Failed)
    }

    private suspend fun waitUntil(predicate: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (!predicate() && System.nanoTime() < deadline) {
            delay(10)
        }
        assertTrue("condition not met within timeout", predicate())
    }
}
