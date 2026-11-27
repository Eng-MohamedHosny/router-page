# M3: Downloads, Uploads, and `net/` Enhancements (2026-11-27)

What this branch adds to `mobile-app/`:
- New `downloads/` package (`io.github.engmohamedhosny.routerpage.downloads`) and its JVM unit test suite.
- Small `net/` + `discovery/Gateways` improvements from `docs/mobile/discovery-notes.md` (`LanNetworks.cellularActive`, `LanNetwork.defaultGateways`).

**Nothing is wired into `App.kt`, `MainActivity.kt`, `web/**`, or `ui/**` yet** (those belong to the orchestrator's integration pass). Everything here is JVM-tested only.

---

## 1. Files & APIs

### `downloads/`
| File | What |
|---|---|
| `FilenameResolver.kt` | RFC 6266 / RFC 5987 `Content-Disposition` parser (`filename*` UTF-8 / ISO-8859-1, quoted strings with escapes & semicolons, raw legacy ISO-8859-1 / UTF-8 header bytes), path-traversal / control / bidi-override sanitization, extension fallback from MIME type, URL fallback, and `normalizeMimeType`. |
| `RouterDownloader.kt` | GET downloader using `Scope` + `Dialer` (`net.LanDialer`) + `TlsLadder` / `LegacyTlsClient` (sharing warm rung cache with `ProxyServer.ladder`). Never uses Android's `DownloadManager`. Never follows redirects (`DownloadResult.Redirect`), decodes `Content-Length` / `chunked` / EOF bodies straight into a caller-supplied `OutputStream`, enforces a 64 MB cap (`DEFAULT_MAX_BYTES`), supports `DownloadCancellation` + coroutine cancellation, and emits `DownloadProgress`. |
| `SafSaveHelper.kt` | Pure SAF save helpers: `planSave(...) -> SaveDocumentSpec`, `createDocumentIntent(...) -> Intent(ACTION_CREATE_DOCUMENT)`, and `openOutputStream(contentResolver, uri)` (`"wt"` with default fallback). Zero storage permissions on API 24–36. |
| `FileUploadHelper.kt` | Pure upload helpers: `FileChooserSpec.fromParams(params)` / `createOpenDocumentIntent(params)` (`ACTION_OPEN_DOCUMENT`, `EXTRA_ALLOW_MULTIPLE`, `EXTRA_MIME_TYPES`, widening custom router extensions like `.bin`/`.cfg`/`.rom` to `*/*` so Android SAF never grays out router backups), and `parseResult(resultCode, data) -> Array<Uri>?`. |
| `BlobDownloadProtocol.kt` | Pure JVM wire protocol, ES5-compatible document-start JS constant (`SCRIPT_TEMPLATE`), and `BlobTransferCoordinator` state machine (lock-step 256 KB chunk/`ack` backpressure, 32 MB cap enforced independently on both JS and Kotlin sides, disk writes on `Dispatchers.IO`). |
| `BlobDownloadChannel.kt` | Opt-in `WebViewCompat` bridge mirroring `signin/CredentialChannel` with a separate random 128-bit nonce and isolated `MessageChannel` carrying zero credentials (`install`, `connect`, `disconnect`, `remove`). |
| `DownloadJson.kt` | Small self-contained JSON reader/writer for `BlobDownloadProtocol` (no `org.json` stub issues in JVM tests, no coupling to `signin/`). |

### `net/` and `discovery/`
- `LanNetworks.cellularActive: Boolean` (default `false` on the interface; implemented by `LanStore` and tracked in `NetworkTracker` via a dedicated `TRANSPORT_CELLULAR` + `NET_CAPABILITY_INTERNET` callback with `VALIDATED` removed, using `ACCESS_NETWORK_STATE` only — avoids IMS/VoLTE/MMS signalling networks triggering false positives).
- `LanNetwork.defaultGateways: List<InetAddress>` (default `emptyList()` on the interface; `NetworkTracker.AndroidLanNetwork` exposes default-route gateways first in both `defaultGateways` and `gateways`).
- `Gateways(networks)` now reads `networks.cellularActive` and prioritizes `defaultGateways` ahead of non-default route gateways (IPv4 before IPv6 within each tier). A `@Deprecated` secondary constructor and `mobileDataProbe` are kept for trivial source compatibility during parallel merges.

---

## 2. Wiring Guide (for `App.kt`, `MainActivity.kt`, `web/**`)

### A. App-scoped `RouterDownloader` and `Gateways`
```kotlin
// In App.kt (reusing the proxy's Scope, LanDialer, and TlsLadder):
val downloader = RouterDownloader(
    scope = scope,
    dialer = dialer,
    sharedLadder = proxy.ladder,
)

// Discovery no longer needs Gateways.mobileDataProbe(context):
val gateways = Gateways(networks)
```

### B. Standard GET downloads (`WebView.setDownloadListener`)
```kotlin
webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
    // Reject non-http(s) URLs early (blob: downloads are handled by BlobDownloadChannel).
    if (RouterDownloader.parseUrl(url) == null) return@setDownloadListener

    val cookie = CookieManager.getInstance().getCookie(url)
    pendingRequest = DownloadRequest(
        url = url,
        userAgent = userAgent,
        contentDisposition = contentDisposition,
        mimeType = mimeType,
        contentLength = contentLength,
        cookie = cookie,
        referer = webView.url,
    )
    val spec = SafSaveHelper.planSave(contentDisposition, url, mimeType)
    createDocumentLauncher.launch(SafSaveHelper.createDocumentIntent(spec))
}

// In ActivityResultLauncher callback for createDocumentLauncher:
fun onCreateDocumentResult(uri: Uri?) {
    val request = pendingRequest.also { pendingRequest = null } ?: return
    if (uri == null) return
    val cancellation = DownloadCancellation()
    activeDownloadCancellation = cancellation
    lifecycleScope.launch(Dispatchers.IO) {
        val result = try {
            SafSaveHelper.openOutputStream(contentResolver, uri).use { out ->
                app.downloader.download(
                    request = request,
                    output = out,
                    onProgress = { progress -> /* update UI */ },
                    cancellation = cancellation,
                )
            }
        } catch (e: IOException) {
            DownloadResult.StorageError(e.message ?: "Cannot open file")
        }
        // Handle DownloadResult:
        // - Success -> show saved snackbar with result.suggestedFilename
        // - Redirect -> never auto-followed; inform user (or let them confirm/open)
        // - SizeLimitExceeded -> show 64 MB limit message & delete empty SAF doc via DocumentsContract.deleteDocument
        // - Cancelled -> delete partial SAF doc
        // - Failed(error, detail) / HttpError / StorageError -> show error & clean up partial doc
    }
}
```
> Note: On failure or cancellation after SAF creates a 0-byte or partial document, call `DocumentsContract.deleteDocument(contentResolver, uri)` (wrapped in `runCatching`) so no stale empty file is left behind.

### C. Opt-in `blob:` downloads (`BlobDownloadChannel`)
```kotlin
// When opening a router WebView (opt-in):
val blobChannel = BlobDownloadChannel(webView)
blobChannel.install(routerAddress.helperOrigins())

// In RouterClient.onPageCommitVisible / onPageFinished (main frame):
Origin.of(url)?.toString()?.let { origin ->
    blobChannel.connect(
        origin = origin,
        onOffer = { offer ->
            pendingBlobOffer = offer
            createDocumentLauncher.launch(
                SafSaveHelper.createDocumentIntent(offer.suggestedFilename, offer.mimeType),
            )
        },
        onRejected = { reason, _ -> /* e.g. "too-large" (> 32 MB) or "busy" */ },
    )
}

// On SAF result for a pending BlobOffer:
// - uri == null -> offer.cancel()
// - uri != null -> launch(Dispatchers.IO) { openOutputStream(cr, uri).use { offer.accept(it, onProgress, cancellation) } }

// On router close:
blobChannel.remove()
```

### D. File uploads (`WebChromeClient.onShowFileChooser`)
```kotlin
override fun onShowFileChooser(
    webView: WebView,
    filePathCallback: ValueCallback<Array<Uri>>,
    fileChooserParams: FileChooserParams,
): Boolean {
    // Cancel any previous unresolved callback so WebView never wedges <input type="file">.
    pendingFileCallback?.onReceiveValue(null)
    pendingFileCallback = filePathCallback
    return try {
        openDocumentLauncher.launch(FileUploadHelper.createOpenDocumentIntent(fileChooserParams))
        true
    } catch (_: ActivityNotFoundException) {
        pendingFileCallback = null
        false
    }
}

// In ActivityResultLauncher callback for openDocumentLauncher:
fun onOpenDocumentResult(resultCode: Int, data: Intent?) {
    val cb = pendingFileCallback.also { pendingFileCallback = null } ?: return
    cb.onReceiveValue(FileUploadHelper.parseResult(resultCode, data))
}
```

---

## 3. Security Reasoning for `blob:` Downloads

- **Isolation from credentials:** `BlobDownloadChannel` uses its own per-install 128-bit random nonce and its own `WebMessageChannel`, completely separate from `signin/CredentialChannel`. No credentials ever touch `BlobDownloadChannel` or its JS helper.
- **Main-frame & origin scoped:** the helper exits immediately when `window !== window.top`, is only installed for the router's own private origins (`opt-in`), and only accepts the initial `MessagePort` when `e.source === null && e.data === NONCE && e.ports.length === 1`, calling `stopImmediatePropagation()` and removing its window listener immediately.
- **Why the only risk is resource consumption:** unlike sign-in (which injects secrets the page does not know), a `blob:` download only transfers data that page JS *already possesses* and can construct arbitrarily. Therefore, confidentiality is not at stake; the threat model is **RAM / storage DoS** by a buggy or malicious page.
- **Mitigations:**
  1. **32 MB hard cap** enforced independently in **both** JS (refuses before calling `FileReader`) and Kotlin (aborts if cumulative decoded bytes exceed 32 MB, even if JS lies in `offer.size`).
  2. **Lock-step 256 KB streaming (`chunk` -> `ack`):** JS will not slice or read the next 256 KB chunk until Kotlin writes the previous chunk to SAF on `Dispatchers.IO` and sends `ack`. Peak memory stays ~512 KB–1 MB even for a 32 MB file on a 1 GB Android Go phone.
  3. **Single active transfer:** concurrent offers while one is pending/streaming are rejected (`busy`) and cancelled.
  4. **Explicit user confirmation:** zero bytes are read or written until the user picks a destination in SAF (`offer` -> `accept`). Cancelling SAF sends `cancel` so JS drops its `Blob` reference immediately.
  5. **Bounded `URL.createObjectURL` tracking:** at most 32 blob URLs are retained in the JS map (FIFO eviction), and revoked URLs are cleared after a 5 s grace window (long enough to survive synchronous `a.click(); URL.revokeObjectURL(url)`).

---

## 4. POST-Backed Config Downloads — Design Only (Not Implemented Yet)

### Why `DownloadListener` Cannot Handle POST Attachments
When a router's "Backup Configuration" button submits an HTML `<form method="POST">` that responds with `Content-Disposition: attachment`, Android WebView cancels the navigation and fires `DownloadListener.onDownloadStart(url, ...)`. However, `DownloadListener` provides **only the URL**—not the HTTP method, form body, `multipart/form-data` fields, or one-time CSRF/session tokens. Replaying that URL as a `GET` in `RouterDownloader` either fails with 400/405 or returns the router's login/error HTML page.

### Proposed Design (If Real Routers Need It)
1. **Opt-in form-submit interceptor (document-start helper):**
   - Installed only for router models/pages confirmed to use POST-backed config export (or gated by an explicit per-model rule matching the backup form's `action` path / button).
   - Listens for capture-phase `submit` events and wraps `HTMLFormElement.prototype.submit` for matching POST forms.
   - Captures the submitting button's `name`/`value` (from `SubmitEvent.submitter`, falling back to last clicked submit control on older WebViews), builds the body matching `form.enctype`:
     - `application/x-www-form-urlencoded` (default) via `URLSearchParams(new FormData(form))`;
     - `multipart/form-data` via `new FormData(form)`.
   - Calls `fetch(form.action, { method: 'POST', body, credentials: 'include', redirect: 'manual' })`.
     - Because `fetch()` runs inside WebView, it automatically routes through the app's in-app proxy, LAN `Dialer`, legacy TLS ladder, and WebView's live cookie jar.
   - Inspects the response:
     - If `response.type === 'opaqueredirect'` or `response.status` is not 2xx -> do **not** swallow it; let the user see the error or replay normal navigation (e.g. expired session redirecting to login).
     - If `Content-Disposition` contains `attachment` (or `Content-Type` is non-HTML binary such as `application/octet-stream`): check `Content-Length` ≤ 32 MB, read `response.blob()`, and pass it directly into `BlobDownloadProtocol`'s `offerBlob(id, parsedFilename, blob)` path -> SAF save!
     - Otherwise (normal HTML page response): fall back cleanly without hijacking form submission.
2. **Important edge cases to account for once evidence is collected:**
   - **Framesets / iframes:** legacy router UIs (notably Huawei HG531) render their admin panels inside `<frame>` / `<iframe>`. If the backup form lives in a subframe, the helper either needs a controlled subframe bridge (posting to the main frame or installing on same-origin subframes with a scoped nonce) rather than exiting on `window !== window.top`.
   - **Legacy charsets:** forms with `accept-charset` or non-UTF-8 pages (ISO-8859-1 / GB2312) may differ from `FormData`'s UTF-8 encoding if non-ASCII values are present (rare for backup buttons, which usually submit ASCII CSRF tokens).
   - **One-time CSRF tokens:** if a backup form consumes a single-use token on POST, we must never double-submit (neither before nor after a failed `fetch`).

### Real-Router Evidence Needed First (READ-ONLY — NEVER Submit)
Before implementing POST-backed downloads, inspect the backup/export pages on the real routers strictly **read-only** (owner logs in manually; GET/DOM inspection only, **never submit** any backup/restore/reboot form):
1. **Huawei HG531 (`192.168.1.250`)** — Maintenance / Device / Configuration File backup page:
   - Is the backup button a `GET` link, a `POST` `<form>`, or XHR + `blob:`?
   - Does it live in the top frame or inside a `<frame>` / `<iframe>`?
   - Record the form's `action`, `method`, `enctype`, hidden token fields (names only, never secret values), and the JS handler attached to the button.
2. **ZyXEL VMG3625 (`192.168.1.1`)** — Maintenance -> Backup/Restore page:
   - Same questions: GET vs POST vs `fetch`/`blob:`, top frame vs iframe, endpoint path, `Content-Disposition` / `Content-Type`, and typical backup file size.
3. Also check if either router exposes diagnostic/system-log downloads and whether they use the same mechanism.

If both routers use GET or `blob:` downloads, POST-backed downloads remain documented as a v1 limitation (per `docs/mobile/android-plan.md` §5).

---

## 5. Verification
- `./gradlew -Dorg.gradle.jvmargs=-Xmx1g testDebugUnitTest assembleRelease`: **286 tests across 34 suites, 0 failed, 0 skipped** — including **26 new tests** (`FilenameResolverTest`: 9, `RouterDownloaderTest`: 10, `BlobDownloadProtocolTest`: 5, `LanStoreTest`: +1, `GatewaysTest`: +1).
- `assembleRelease` (R8 full mode + `lintVitalRelease`): passed (`app-release.apk`, 1,687,863 bytes).
