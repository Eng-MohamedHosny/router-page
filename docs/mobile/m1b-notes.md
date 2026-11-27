# M1-B notes: WebView layer hardening (2026-11-27)

## Summary of changes
1. **`shouldInterceptRequest` pre-filter (`web/IpLiteralClassifier.kt`, `web/RequestPreFilter.kt`, `web/RouterClient.kt`)**
   - Pure, zero-DNS IPv4 / IPv6 / IPv4-mapped IPv6 parser and classifier self-contained in `web/` (never calls `InetAddress.getByName`, never imports `proxy/` internals).
   - Rejects non-`http(s)` schemes and `PUBLIC` IP literals immediately with an empty `403` `WebResourceResponse` carrying `X-RouterPage-Error: out-of-scope`.
   - Hostnames and non-public IP literals (`PRIVATE`, `LOOPBACK`, `LINK_LOCAL`, `RESERVED`) pass through to the in-app proxy so the proxy remains the single authority for DNS, `allowLoopback`, and APIPA/scope errors.
2. **Navigation policy (`web/NavigationPolicy.kt`, `web/RouterClient.kt`, `MainActivity.kt`, `ui/DebugScreen.kt`)**
   - `shouldOverrideUrlLoading` blocks all non-`http(s)` schemes (`intent:`, `file:`, `content:`, `javascript:`, `android-app:`, `data:`, `blob:`, etc.).
   - Main-frame public `http(s)` links (public IP literals and cross-host public hostnames) invoke `onExternalLink(view, uri)` → confirmation `AlertDialog` in `DebugScreen` → `Intent.ACTION_VIEW` with `Intent.CATEGORY_BROWSABLE` (and `ActivityNotFoundException` handling). Public subframe navigations are silently blocked.
   - Private/local IP literals, local hostnames (single-label and `.local`/`.lan`/`.home`/`.home.arpa`/`.internal`/`.localdomain`/`.localhost`/`.arpa`), and same-host navigations stay inside the WebView.
   - If `window.open()` targets a public URL, the empty child window is closed behind the confirmation dialog.
3. **WebView settings & autofill/content-capture hardening (`web/RouterWebView.kt`, `web/HardenedWebView.kt`, `res/layout/router_web_view.xml`)**
   - Zero `addJavascriptInterface` calls anywhere in the app.
   - File/content/universal-file-URL access off; geolocation off; `onPermissionRequest` denies; Safe Browsing off; mixed content compatibility mode; wide viewport + overview + pinch zoom (`builtInZoomControls=true`, `displayZoomControls=false`); `setSupportMultipleWindows(true)` + `javaScriptCanOpenWindowsAutomatically=true`.
   - Service workers blocked via `ServiceWorkerControllerCompat`: `shouldInterceptRequest` returns an empty `403` (fixing M0's null-body 200), with `blockNetworkLoads=true`, `allowFileAccess=false`, `allowContentAccess=false`.
   - `WebSettingsCompat` privacy toggles disabled when supported: `SAFE_BROWSING_ENABLE`, `ATTRIBUTION_REGISTRATION_BEHAVIOR`, `SPECULATIVE_LOADING`, `PAYMENT_REQUEST`, `WEB_AUTHENTICATION`, `ENTERPRISE_AUTHENTICATION_APP_LINK_POLICY`.
   - Autofill / content-capture layers applied (see detailed API-level findings below).
4. **Child windows & shims (`web/ChildWindowRegistry.kt`, `web/Shims.kt`, `web/RouterWebView.kt`, `MainActivity.kt`, `ui/DebugScreen.kt`)**
   - `onCreateWindow` creates a `HardenedWebView` with identical settings, `RouterClient`, `Chrome`, and `Shims.install` (`assets/compat/ie-shims.js` via `addDocumentStartJavaScript`, with `evaluateJavascript` fallback at `onPageStarted`), shown in a full-screen `Dialog` with a `✕` close button.
   - Both `onCloseWindow` (`window.close()`) and `✕` (or Back) remove the window and call `RouterWebView.destroySafely` (detach from parent, `stopLoading`, `onPause`, `removeAllViews`, `destroy`).
   - Hard cap of **2** open child windows (`ChildWindowRegistry`).
5. **`onRenderProcessGone` recovery (`web/RenderCrashRecovery.kt`, `web/RouterClient.kt`, `MainActivity.kt`, `ui/DebugScreen.kt`)**
   - API 26+: handles `onRenderProcessGone` by destroying any child WebViews and the crashed main WebView, creating a fresh main WebView (keyed in Compose via `webViewKey` so `AndroidView` remounts), setting status `"Page crashed, reloading..."`, and reloading the last URL at most **once** per crash (`RenderCrashRecovery` prevents infinite crash-reload loops). API 24–25 render in-process and restart cleanly.
6. **Manifest & backups (`AndroidManifest.xml`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`)**
   - Verified `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|uiMode"` (no `locale` or `density`).
   - Verified `android:allowBackup="false"`, explicit `@xml/backup_rules` (`<full-backup-content>` excluding `root`, `file`, `database`, `sharedpref`, `external` with `path="."`), and `@xml/data_extraction_rules` (both `<cloud-backup>` and `<device-transfer>` excluding all 5 domains with `path="."`).
   - Verified `ACCESS_LOCAL_NETWORK` is not declared (`targetSdk` is 36).
7. **Release logging redaction (`RpLog.kt`)**
   - Added `RpLog.event(code) { detail }` so release builds never invoke `detail` and emit only validated coarse event codes.
   - Added release redaction to `RpLog.i(message)` (used by `App.kt` → `ProxyServer` and `CredentialChannel.kt`): in release builds, known proxy/app/channel messages are reduced to fixed allowlisted coarse codes and any unrecognized freeform string is suppressed (`null`), guaranteeing hosts, IPs, ports, URLs, paths, cipher names, realms, and page titles never appear in release logcat. Debug builds keep full detail.
8. **Error mapping (`web/RouterError.kt`, `web/RouterClient.kt`, `MainActivity.kt`, `ui/DebugScreen.kt`)**
   - Reads `X-RouterPage-Error` (case-insensitively) on main-frame `onReceivedHttpError` and renders a plain error panel (`code` + one-line English explanation + Retry/Dismiss) for all 8 proxy error codes (`out-of-scope`, `dns`, `unreachable`, `timeout`, `tls-handshake`, `pin-mismatch`, `vpn-lockdown`, `no-lan-network`, plus unknown fallback). Normal router HTTP errors without the header (e.g. router 401/404) are not covered up.
   - Main-frame `onReceivedError` maps `WebViewClient.ERROR_*` codes into the same panel.
   - Tracks `pageErrorUrl` so Chromium's `onReceivedHttpError` → `onPageStarted` (same URL) sequence does not immediately wipe the error panel.

---

## Autofill / Content Capture: What works per API level
| API level | Measures applied | Effect |
|---|---|---|
| **API 24–25** | `WebSettings.saveFormData = false`; `WebViewDatabase.clearFormData()` in `SessionWipe` | Disables WebView's legacy local form-data autofill database. |
| **API 26–29** | `View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS` on `window.decorView` (before WebView creation), in `res/layout/router_web_view.xml`, overridden in `HardenedWebView.getImportantForAutofill()`, and set in `RouterWebView.configure()`; `HardenedWebView.onProvideAutofillVirtualStructure()` overridden as a no-op | Excludes the Activity and WebView virtual DOM from Android's Autofill framework so no third-party password manager or OS autofill service can read or fill router credentials. |
| **API 30–36** | All of the above, plus `View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS` on `window.decorView`, in `router_web_view.xml`, overridden in `HardenedWebView.getImportantForContentCapture()`, and set in `RouterWebView.configure()`; `WebSettingsCompat` attribution, speculative loading, payment request, web authentication, enterprise auth, and Safe Browsing disabled | Excludes router pages from Android's Content Capture service and disables WebView privacy-chatter APIs exposed in `androidx.webkit:1.18.0`. |

### Empirical finding on `rp-api36` (WebView `134.0.6998.135`)
Even with every Android/WebView API above active **before** `WebView` construction, WebView 134's native Chromium `AutofillCrowdsourcingManager` **still emits `CONNECT content-autofill.googleapis.com:443`** whenever a loaded page contains `<form>` inputs (observed on both the JVM mock router login page and a minimal scratch `<form>` page).

- **Why:** Chromium `android_webview` initializes `AndroidAutofillManager` / `AutofillCrowdsourcingManager` based on the OS-level `AutofillManager.isEnabled()` state rather than the `View`'s `importantForAutofill` flag, and `androidx.webkit:1.18.0` exposes no API to disable autofill crowdsourcing.
- **Security impact:** None — because `ProxyController.setProxyOverride` uses `removeImplicitRules()` with no `addDirect()`, every `CONNECT content-autofill.googleapis.com:443` hits our loopback proxy and is immediately refused (`403` / `public`), so zero packets leave the device. Meanwhile `IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS` + `IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS` + the no-op `onProvideAutofillVirtualStructure` still block local OS Autofill / Content Capture services from inspecting router form contents.

---

## Needs from the proxy (M1-A)
1. **`X-RouterPage-Error` header contract:** Emit `X-RouterPage-Error: <code>` with one of `out-of-scope | dns | unreachable | timeout | tls-handshake | pin-mismatch | vpn-lockdown | no-lan-network` on HTTP error responses (`403`/`502`/`504`, etc.) for main-frame requests.
   - **Important note on `CONNECT` vs HTTPS main-frame errors:** When a `CONNECT` tunnel fails before downstream TLS (e.g. `tls-handshake`, `pin-mismatch`, `vpn-lockdown`, `unreachable`, `timeout`, `dns`, `out-of-scope`), Chromium surfaces a `CONNECT` non-200 response as `onReceivedError(ERROR_CONNECT / ERR_TUNNEL_CONNECTION_FAILED)` rather than `onReceivedHttpError` (Chromium strips custom headers from `CONNECT` error responses). If M1-A wants `onReceivedHttpError` to receive `X-RouterPage-Error` for HTTPS failures as well as HTTP failures, the proxy will need to either return the HTTP error response **inside** the downstream MITM TLS tunnel (which M0 already establishes before dialling the router!) OR expose a side-channel lookup on `RouterTransport` (e.g. `lastConnectError(host, port)`) that `RouterClient.onReceivedError` can consult in M2.
2. **Release logging alignment:** `App.kt` currently passes `RpLog::i` to `ProxyServer`. `RpLog.i` now automatically maps known M0 proxy log formats to coarse event codes and suppresses unrecognized freeform strings in release builds. As M1-A adds new proxy log lines, either emit them via `RpLog.event(code) { detail }` or note any new `log(...)` prefixes that should appear in release logcat.
3. **Optional noise reduction for `content-autofill.googleapis.com`:** Since WebView 134 cannot be stopped from issuing `CONNECT content-autofill.googleapis.com:443` on form pages, the proxy will keep refusing it (4 retries per form load); M1-A may optionally keep refusing it silently without warning-level diagnostics.

---

## Verification
- **JVM unit tests + R8 release build (`./gradlew testDebugUnitTest assembleRelease`):**
  - **54 tests, 0 failed, 0 skipped** (24 new tests in `src/test/.../web/`: `RequestPreFilterTest` 7, `NavigationPolicyTest` 5, `RouterErrorTest` 5, `RpLogRedactionTest` 4, `RenderCrashRecoveryTest` 2, `ChildWindowRegistryTest` 1; plus existing 30 tests).
  - `lintVitalRelease` passed; R8 release APK assembled (`1,671,479` bytes).
- **Emulator smoke-check on `rp-api36` (Android 16, WebView `134.0.6998.135`) against JVM mock (`10.0.2.2:18443`) and a temporary scratch HTTP server (`10.0.2.2:18099`):**
  - JVM mock HTTPS page loads cleanly (`RPTEST summary` all `ok`: script, other-port-script, css, xhr, wss, page-messages).
  - Public hostname link (`https://example.com/help`) and public IP link (`http://8.8.8.8/test`) both trigger the `"Open external link?"` `AlertDialog` confirmation.
  - Direct load of `http://8.8.8.8/` is rejected immediately by `shouldInterceptRequest` (`prefilter.blocked`, never hits proxy) and displays the `out-of-scope` error panel.
  - `window.open` opens the full-screen child `Dialog` with `✕`; `window.close()` and `✕` both close and destroy it; opening 3 children enforces the cap of 2 (`child.cap` logged).
  - HTTP `502` with `X-RouterPage-Error: tls-handshake` displays the error panel with `tls-handshake` and its one-line explanation (verified after fixing `onReceivedHttpError` → `onPageStarted` ordering via `pageErrorUrl`).
  - Autofill/content-capture verified: `CONNECT content-autofill.googleapis.com:443` still emitted by WebView 134 native crowdsourcing and refused locally by the proxy (documented above).
  - Emulator and mock servers killed after verification.

## Deviations
- **`content-autofill.googleapis.com`:** Still emitted by WebView 134's native `AutofillCrowdsourcingManager` despite `IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS`, `IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS`, XML-level pre-construction attributes, and no-op `onProvideAutofillVirtualStructure`. Documented above; fail-closed proxy blocks it locally with zero external egress.
- **IE shims wired early:** `Shims.kt` was added now (loading the already-generated `assets/compat/ie-shims.js`) because Task 4 specifies child WebViews get the same client, settings, and shims.
- **`onRenderProcessGone`:** Covered by unit tests (`RenderCrashRecoveryTest`) and code inspection; live process-kill on Play Store `rp-api36` could not signal WebView's separate UID sandboxed renderer without root.
