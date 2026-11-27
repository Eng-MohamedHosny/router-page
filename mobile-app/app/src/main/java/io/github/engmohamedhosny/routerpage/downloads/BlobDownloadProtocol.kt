package io.github.engmohamedhosny.routerpage.downloads

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Abstraction over one end of a `WebMessagePortCompat`, so the blob download state machine is
 * completely testable on the JVM without a WebView.
 */
interface BlobPort {
    fun send(message: String)
    fun close()
}

/** Result of streaming one `blob:` download into a caller-provided SAF [OutputStream]. */
sealed interface BlobDownloadResult {
    data class Success(val bytesWritten: Long) : BlobDownloadResult
    data class SizeLimitExceeded(val maxBytes: Long, val sizeBytes: Long) : BlobDownloadResult
    data class Cancelled(val bytesWritten: Long) : BlobDownloadResult
    data class Failed(val reason: String) : BlobDownloadResult
}

/** Messages posted from the document-start JS helper to Kotlin over the private `MessagePort`. */
sealed interface BlobIncoming {
    data object Ready : BlobIncoming
    data class Offer(val id: String, val filename: String, val mimeType: String, val sizeBytes: Long) : BlobIncoming
    data class Chunk(val id: String, val seq: Int, val dataBase64: String) : BlobIncoming
    data class End(val id: String, val totalBytes: Long) : BlobIncoming
    data class Error(val id: String, val reason: String, val sizeBytes: Long? = null) : BlobIncoming
}

/**
 * One pending `blob:` download offered by the page's main frame.
 *
 * The UI opens SAF (`SafSaveHelper.createDocumentIntent(suggestedFilename, mimeType)`) first:
 * - if the user chooses a file, call [accept] with the opened SAF [OutputStream];
 * - if the user cancels the picker, call [cancel] so JS drops the `Blob` handle immediately.
 */
class BlobOffer internal constructor(
    val id: String,
    val suggestedFilename: String,
    val mimeType: String,
    val sizeBytes: Long,
    private val acceptAction: suspend (OutputStream, (DownloadProgress) -> Unit, DownloadCancellation) -> BlobDownloadResult,
    private val cancelAction: () -> Unit,
) {
    /** Accepts the offer, streams chunks to [output], and finishes when the blob completes or aborts. */
    suspend fun accept(
        output: OutputStream,
        onProgress: (DownloadProgress) -> Unit = {},
        cancellation: DownloadCancellation = DownloadCancellation(),
    ): BlobDownloadResult = acceptAction(output, onProgress, cancellation)

    /** Declines or cancels this offer so the page drops its `Blob` reference. */
    fun cancel() = cancelAction()
}

/**
 * Pure wire protocol and document-start JS helper for opt-in `blob:` downloads (plan §5).
 *
 * Security model:
 * - Completely separate from `signin/CredentialChannel`: uses its own per-install 128-bit random
 *   nonce and its own `MessageChannel`, and carries **zero credentials**.
 * - Main-frame only (`window === window.top`).
 * - Page JS can always construct and send itself arbitrary bytes, so the only risk on this channel
 *   is resource exhaustion (RAM / disk). That is mitigated by:
 *   1. Enforcing [MAX_BLOB_BYTES] (32 MB) independently in **both** JS (refuse before reading) and
 *      Kotlin (abort if decoded chunk sum exceeds the cap);
 *   2. Allowing at most one active transfer at a time;
 *   3. Lock-step `chunk` -> `ack` backpressure with [CHUNK_BYTES] (256 KB) slices so peak RAM stays
 *      under ~1 MB even for a 32 MB download on a 1 GB phone;
 *   4. Requiring explicit user confirmation via SAF (`offer` -> `accept`) before any bytes stream.
 */
object BlobDownloadProtocol {

    const val MAX_BLOB_BYTES: Long = 32L * 1024L * 1024L
    const val CHUNK_BYTES: Int = 256 * 1024
    private const val MAX_TRACKED_URLS = 32

    fun newNonce(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        val out = StringBuilder(32)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    /**
     * Produces the document-start JS helper with [nonce], [maxBytes], and [chunkBytes] substituted.
     * Opt-in: only injected when the caller calls `BlobDownloadChannel.install(...)`.
     */
    fun script(
        nonce: String,
        maxBytes: Long = MAX_BLOB_BYTES,
        chunkBytes: Int = CHUNK_BYTES,
    ): String {
        require(nonce.isNotEmpty() && nonce.all { it in "0123456789abcdef" }) { "nonce must be lowercase hex" }
        require(maxBytes > 0L) { "maxBytes must be positive" }
        require(chunkBytes in 1024..(4 * 1024 * 1024)) { "chunkBytes out of range" }
        return SCRIPT_TEMPLATE
            .replace("__NONCE__", nonce)
            .replace("__MAX_BYTES__", maxBytes.toString())
            .replace("__CHUNK_BYTES__", chunkBytes.toString())
            .replace("__MAX_URLS__", MAX_TRACKED_URLS.toString())
    }

    fun acceptMessage(id: String): String =
        DownloadJson.writeObject(mapOf("type" to "accept", "id" to id))

    fun ackMessage(id: String, seq: Int): String =
        DownloadJson.writeObject(mapOf("type" to "ack", "id" to id, "seq" to seq))

    fun cancelMessage(id: String): String =
        DownloadJson.writeObject(mapOf("type" to "cancel", "id" to id))

    fun parseIncoming(raw: String?): BlobIncoming? {
        val map = DownloadJson.parseObjectOrNull(raw) ?: return null
        return when (map["type"] as? String) {
            "ready" -> BlobIncoming.Ready
            "offer" -> {
                val id = map["id"] as? String ?: return null
                val filename = map["filename"] as? String ?: ""
                val mimeType = map["mimeType"] as? String ?: ""
                val size = (map["size"] as? Number)?.toLong() ?: return null
                BlobIncoming.Offer(id, filename, mimeType, size)
            }
            "chunk" -> {
                val id = map["id"] as? String ?: return null
                val seq = (map["seq"] as? Number)?.toInt() ?: return null
                val data = map["data"] as? String ?: return null
                BlobIncoming.Chunk(id, seq, data)
            }
            "end" -> {
                val id = map["id"] as? String ?: return null
                val total = (map["totalBytes"] as? Number)?.toLong() ?: return null
                BlobIncoming.End(id, total)
            }
            "error" -> {
                val id = map["id"] as? String ?: ""
                val reason = map["reason"] as? String ?: "unknown"
                val size = (map["size"] as? Number)?.toLong()
                BlobIncoming.Error(id, reason, size)
            }
            else -> null
        }
    }

    private const val HEX = "0123456789abcdef"

    /**
     * Document-start JS helper constant (ES5-compatible for WebView 119 / API 24+).
     *
     * Intercepts:
     * - `URL.createObjectURL(blob)` (keeps a bounded reference map so synchronous
     *   `a.click(); URL.revokeObjectURL(url)` still succeeds);
     * - detached or attached `HTMLAnchorElement.prototype.click()` on `<a download href="blob:...">`;
     * - capture-phase clicks on attached `<a download href="blob:...">`.
     */
    const val SCRIPT_TEMPLATE: String = """
(function () {
  if (window !== window.top) return;
  var NONCE = '__NONCE__';
  var MAX_BYTES = __MAX_BYTES__;
  var CHUNK_BYTES = __CHUNK_BYTES__;
  var MAX_URLS = __MAX_URLS__;

  var stop = Event.prototype.stopImmediatePropagation;
  var prevent = Event.prototype.preventDefault;
  var addWin = window.addEventListener;
  var remWin = window.removeEventListener;
  var parse = JSON.parse;
  var stringify = JSON.stringify;
  var NativeBlob = window.Blob;
  var NativeFileReader = window.FileReader;
  var NativeUint8Array = window.Uint8Array;
  var nativeBtoa = window.btoa;
  var nativeFetch = window.fetch ? window.fetch.bind(window) : null;
  var nativeSetTimeout = window.setTimeout.bind(window);
  var nativeFromCharCode = String.fromCharCode;

  var blobs = {};
  var blobKeys = [];
  var port = null;
  var seqId = 0;
  var active = null;

  if (window.URL && typeof URL.createObjectURL === 'function') {
    var nativeCreate = URL.createObjectURL.bind(URL);
    var nativeRevoke = typeof URL.revokeObjectURL === 'function' ? URL.revokeObjectURL.bind(URL) : null;
    URL.createObjectURL = function (obj) {
      var url = nativeCreate(obj);
      if (obj && NativeBlob && (obj instanceof NativeBlob) && typeof url === 'string' && url.indexOf('blob:') === 0) {
        if (!Object.prototype.hasOwnProperty.call(blobs, url)) {
          blobKeys.push(url);
          while (blobKeys.length > MAX_URLS) {
            var oldest = blobKeys.shift();
            delete blobs[oldest];
          }
        }
        blobs[url] = obj;
      }
      return url;
    };
    if (nativeRevoke) {
      URL.revokeObjectURL = function (url) {
        nativeRevoke(url);
        if (typeof url === 'string' && Object.prototype.hasOwnProperty.call(blobs, url)) {
          nativeSetTimeout(function () { delete blobs[url]; }, 5000);
        }
      };
    }
  }

  function post(obj) {
    if (!port) return;
    try { port.postMessage(stringify(obj)); } catch (x) {}
  }

  function arrayBufferToBase64(buf) {
    var bytes = new NativeUint8Array(buf);
    var out = [];
    var step = 8192;
    for (var i = 0; i < bytes.length; i += step) {
      var end = i + step < bytes.length ? i + step : bytes.length;
      out.push(nativeFromCharCode.apply(null, bytes.subarray(i, end)));
    }
    return nativeBtoa(out.join(''));
  }

  function sendNextChunk() {
    var t = active;
    if (!t || !t.accepted) return;
    if (t.offset >= t.blob.size) {
      var total = t.offset;
      var id = t.id;
      active = null;
      post({ type: 'end', id: id, totalBytes: total });
      return;
    }
    var end = t.offset + CHUNK_BYTES;
    if (end > t.blob.size) end = t.blob.size;
    var slice = t.blob.slice(t.offset, end);
    var reader = new NativeFileReader();
    reader.onload = function () {
      if (active !== t) return;
      var data;
      try {
        data = arrayBufferToBase64(reader.result);
      } catch (x) {
        active = null;
        post({ type: 'error', id: t.id, reason: 'encode-failed' });
        return;
      }
      var chunkSeq = t.seq++;
      t.offset = end;
      post({ type: 'chunk', id: t.id, seq: chunkSeq, data: data });
    };
    reader.onerror = function () {
      if (active !== t) return;
      active = null;
      post({ type: 'error', id: t.id, reason: 'read-failed' });
    };
    reader.readAsArrayBuffer(slice);
  }

  function offerBlob(id, filename, blob) {
    if (!blob || typeof blob.size !== 'number') {
      post({ type: 'error', id: id, reason: 'read-failed' });
      return;
    }
    if (blob.size > MAX_BYTES) {
      post({ type: 'error', id: id, reason: 'too-large', size: blob.size });
      return;
    }
    if (active) {
      post({ type: 'error', id: id, reason: 'busy' });
      return;
    }
    active = { id: id, blob: blob, offset: 0, seq: 0, accepted: false };
    post({
      type: 'offer',
      id: id,
      filename: filename || '',
      mimeType: blob.type || '',
      size: blob.size
    });
  }

  function startBlobDownload(anchor) {
    var href = anchor.getAttribute('href') || anchor.href || '';
    var filename = anchor.getAttribute('download') || anchor.download || '';
    var id = 'b' + (++seqId);
    if (active) {
      post({ type: 'error', id: id, reason: 'busy' });
      return;
    }
    if (Object.prototype.hasOwnProperty.call(blobs, href)) {
      offerBlob(id, filename, blobs[href]);
      return;
    }
    if (nativeFetch) {
      nativeFetch(href).then(function (r) { return r.blob(); }).then(
        function (b) { offerBlob(id, filename, b); },
        function () { post({ type: 'error', id: id, reason: 'fetch-failed' }); }
      );
      return;
    }
    try {
      var xhr = new XMLHttpRequest();
      xhr.open('GET', href, true);
      xhr.responseType = 'blob';
      xhr.onload = function () { offerBlob(id, filename, xhr.response); };
      xhr.onerror = function () { post({ type: 'error', id: id, reason: 'fetch-failed' }); };
      xhr.send();
    } catch (x) {
      post({ type: 'error', id: id, reason: 'fetch-failed' });
    }
  }

  function isBlobDownloadAnchor(node) {
    if (!node || node.nodeType !== 1 || node.tagName !== 'A') return false;
    var href = node.getAttribute('href') || node.href || '';
    if (typeof href !== 'string' || href.indexOf('blob:') !== 0) return false;
    return node.hasAttribute('download') || (typeof node.download === 'string' && node.download.length > 0);
  }

  function findBlobAnchor(target) {
    var node = target;
    while (node && node.nodeType === 1) {
      if (isBlobDownloadAnchor(node)) return node;
      node = node.parentNode;
    }
    return null;
  }

  if (window.HTMLAnchorElement && HTMLAnchorElement.prototype && typeof HTMLAnchorElement.prototype.click === 'function') {
    var nativeAnchorClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
      if (port && isBlobDownloadAnchor(this)) {
        startBlobDownload(this);
        return;
      }
      return nativeAnchorClick.apply(this, arguments);
    };
  }

  addWin.call(window, 'click', function (e) {
    if (!port) return;
    var anchor = findBlobAnchor(e.target);
    if (!anchor) return;
    prevent.call(e);
    stop.call(e);
    startBlobDownload(anchor);
  }, true);

  function onMessage(e) {
    if (e.source !== null || e.data !== NONCE || !e.ports || e.ports.length !== 1) return;
    stop.call(e);
    remWin.call(window, 'message', onMessage, true);
    port = e.ports[0];
    port.onmessage = function (ev) {
      var msg;
      try { msg = parse(ev.data); } catch (x) { return; }
      if (!msg || typeof msg.type !== 'string') return;
      if (msg.type === 'accept' && active && active.id === msg.id && !active.accepted) {
        active.accepted = true;
        sendNextChunk();
      } else if (msg.type === 'ack' && active && active.id === msg.id && active.accepted && msg.seq === active.seq - 1) {
        sendNextChunk();
      } else if (msg.type === 'cancel' && active && active.id === msg.id) {
        active = null;
      }
    };
    post({ type: 'ready' });
  }
  addWin.call(window, 'message', onMessage, true);
})();
"""
}

/**
 * Pure JVM state machine that receives `blob:` download frames over a [BlobPort], enforces the
 * 32 MB cap independently on the Kotlin side, decodes base64 chunks, writes them to the caller's
 * SAF [OutputStream] on [ioDispatcher] (never blocking the main thread), sends lock-step `ack`s,
 * and supports immediate cancellation.
 */
class BlobTransferCoordinator(
    private val port: BlobPort,
    private val onOffer: (BlobOffer) -> Unit,
    private val onRejected: (reason: String, sizeBytes: Long?) -> Unit = { _, _ -> },
    private val maxBytes: Long = BlobDownloadProtocol.MAX_BLOB_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val lock = Any()
    private var ready = false
    private var closed = false
    private var active: ActiveTransfer? = null

    val isReady: Boolean get() = synchronized(lock) { ready }

    private class ActiveTransfer(
        val id: String,
        val expectedSize: Long,
        var accepted: Boolean = false,
        var cancelled: Boolean = false,
        val frames: Channel<BlobIncoming> = Channel(Channel.UNLIMITED),
    )

    /** Feeds one raw JSON string received from the page's `MessagePort` (safe on the main thread). */
    fun onMessage(raw: String) {
        val msg = BlobDownloadProtocol.parseIncoming(raw) ?: return
        when (msg) {
            BlobIncoming.Ready -> synchronized(lock) { ready = true }
            is BlobIncoming.Offer -> handleOffer(msg)
            is BlobIncoming.Chunk -> forwardToActive(msg.id, msg)
            is BlobIncoming.End -> forwardToActive(msg.id, msg)
            is BlobIncoming.Error -> handleError(msg)
        }
    }

    fun close() {
        val pending = synchronized(lock) {
            if (closed) return
            closed = true
            val current = active
            active = null
            current?.cancelled = true
            current
        }
        pending?.frames?.close()
        port.close()
    }

    private fun handleOffer(msg: BlobIncoming.Offer) {
        if (msg.sizeBytes < 0L || msg.sizeBytes > maxBytes) {
            port.send(BlobDownloadProtocol.cancelMessage(msg.id))
            onRejected("too-large", msg.sizeBytes)
            return
        }
        val acceptedOffer = synchronized(lock) {
            if (closed || active != null) {
                false
            } else {
                active = ActiveTransfer(id = msg.id, expectedSize = msg.sizeBytes)
                true
            }
        }
        if (!acceptedOffer) {
            port.send(BlobDownloadProtocol.cancelMessage(msg.id))
            onRejected("busy", msg.sizeBytes)
            return
        }

        val spec = SafSaveHelper.planSave(
            contentDisposition = null,
            url = null,
            mimeType = msg.mimeType.ifBlank { null },
            defaultBaseName = msg.filename.ifBlank { FilenameResolver.DEFAULT_BASE_NAME },
        )
        val offer = BlobOffer(
            id = msg.id,
            suggestedFilename = spec.filename,
            mimeType = spec.mimeType,
            sizeBytes = msg.sizeBytes,
            acceptAction = { output, onProgress, cancellation ->
                acceptTransfer(msg.id, output, onProgress, cancellation)
            },
            cancelAction = { cancelTransfer(msg.id) },
        )
        onOffer(offer)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun acceptTransfer(
        id: String,
        output: OutputStream,
        onProgress: (DownloadProgress) -> Unit,
        cancellation: DownloadCancellation,
    ): BlobDownloadResult {
        val transfer = synchronized(lock) {
            val current = active
            if (closed || current == null || current.id != id || current.accepted) return BlobDownloadResult.Cancelled(0L)
            if (cancellation.isCancelled) {
                active = null
                current.cancelled = true
                current.frames.close()
                null
            } else {
                current.accepted = true
                current
            }
        }
        if (transfer == null) {
            port.send(BlobDownloadProtocol.cancelMessage(id))
            return BlobDownloadResult.Cancelled(0L)
        }

        val unsubscribe = cancellation.addListener { cancelTransfer(id) }
        var bytesWritten = 0L
        var nextSeq = 0
        try {
            port.send(BlobDownloadProtocol.acceptMessage(id))
            return withContext(ioDispatcher) {
                while (true) {
                    if (cancellation.isCancelled || synchronized(lock) { transfer.cancelled }) {
                        return@withContext BlobDownloadResult.Cancelled(bytesWritten)
                    }
                    val frame = transfer.frames.receiveCatching().getOrNull()
                        ?: return@withContext BlobDownloadResult.Cancelled(bytesWritten)
                    when (frame) {
                        is BlobIncoming.Chunk -> {
                            if (frame.seq != nextSeq) {
                                abortTransfer(transfer)
                                return@withContext BlobDownloadResult.Failed(
                                    "out-of-order chunk ${frame.seq}, expected $nextSeq",
                                )
                            }
                            val decoded = try {
                                Base64.Default.decode(frame.dataBase64)
                            } catch (_: IllegalArgumentException) {
                                abortTransfer(transfer)
                                return@withContext BlobDownloadResult.Failed("invalid base64 chunk")
                            }
                            val newTotal = bytesWritten + decoded.size
                            if (newTotal > maxBytes) {
                                abortTransfer(transfer)
                                return@withContext BlobDownloadResult.SizeLimitExceeded(maxBytes, newTotal)
                            }
                            try {
                                output.write(decoded)
                            } catch (e: IOException) {
                                abortTransfer(transfer)
                                return@withContext BlobDownloadResult.Failed("storage write failed: ${e.message}")
                            }
                            bytesWritten = newTotal
                            nextSeq = frame.seq + 1
                            onProgress(DownloadProgress(bytesWritten, transfer.expectedSize.takeIf { it >= 0L }))
                            port.send(BlobDownloadProtocol.ackMessage(id, frame.seq))
                        }
                        is BlobIncoming.End -> {
                            finishTransfer(transfer)
                            try {
                                output.flush()
                            } catch (e: IOException) {
                                return@withContext BlobDownloadResult.Failed("storage flush failed: ${e.message}")
                            }
                            return@withContext BlobDownloadResult.Success(bytesWritten)
                        }
                        is BlobIncoming.Error -> {
                            finishTransfer(transfer)
                            return@withContext if (frame.reason == "too-large") {
                                BlobDownloadResult.SizeLimitExceeded(maxBytes, frame.sizeBytes ?: bytesWritten)
                            } else {
                                BlobDownloadResult.Failed(frame.reason)
                            }
                        }
                        else -> Unit
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                BlobDownloadResult.Cancelled(bytesWritten)
            }
        } finally {
            unsubscribe()
            finishTransfer(transfer)
        }
    }

    private fun forwardToActive(id: String, msg: BlobIncoming) {
        val transfer = synchronized(lock) { active?.takeIf { it.id == id && !it.cancelled } } ?: return
        transfer.frames.trySend(msg)
    }

    private fun handleError(msg: BlobIncoming.Error) {
        val transfer = synchronized(lock) {
            active?.takeIf { !it.cancelled && (msg.id.isEmpty() || it.id == msg.id) }
        }
        if (transfer != null && transfer.accepted) {
            transfer.frames.trySend(msg)
        } else {
            if (transfer != null) finishTransfer(transfer)
            onRejected(msg.reason, msg.sizeBytes)
        }
    }

    private fun cancelTransfer(id: String) {
        val cancelled = synchronized(lock) {
            val current = active
            if (current == null || current.id != id) return
            active = null
            current.cancelled = true
            current
        }
        cancelled.frames.close()
        port.send(BlobDownloadProtocol.cancelMessage(id))
    }

    private fun abortTransfer(transfer: ActiveTransfer) {
        finishTransfer(transfer)
        port.send(BlobDownloadProtocol.cancelMessage(transfer.id))
    }

    private fun finishTransfer(transfer: ActiveTransfer) {
        synchronized(lock) {
            if (active === transfer) active = null
        }
        transfer.frames.close()
    }
}
