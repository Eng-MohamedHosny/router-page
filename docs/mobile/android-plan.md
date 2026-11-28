# Router Page for Android: plan v2

Status: **AGREED** with Gemini 4 Neon after round 2 (2026-11-27). v2 folds in round 1 (14 objections: 13 accepted, minSdk 24 argued and accepted); §16 lists the round 2 minor items. Nothing is implemented yet; implementation waits for the owner's go-ahead.

## 1. Goal
The desktop app ported to Android phones: open old ISP router admin pages (TE Data/WE, Orange, Etisalat; Huawei HG531/HG532/HG630, ZyXEL...) that Chrome for Android refuses. The same root cause applies (`docs/browser-plan.md` §2):
- TLS max 1.0/1.1, with weak ciphers and no RFC 5746;
- expired self-signed certificates;
- a **silent hang** when the ClientHello offers TLS 1.3;
- IE-only script.

Android System WebView has no TLS 1.0/1.1, always offers 1.3, and has no hook into the protocol version. **The app has to own the TLS.**

## 2. Tech stack: native Kotlin + Jetpack Compose + System WebView
| Option | Verdict |
|---|---|
| **Native Kotlin, Compose UI, System WebView, a Kotlin in-app proxy** | **Chosen.** The TLS fix is native networking code whatever the UI is. Native gives the smallest APK and RAM, direct `androidx.webkit` (ProxyController, document-start scripts, web message channels), `Network` binding and the Keystore. |
| Flutter | Rejected. `webview_flutter` wraps the same WebView, so all of the proxy/cert/binding/sign-in work stays Kotlin. Adds +6–8 MB APK, +30–60 MB RAM and a second language. |
| React Native / Capacitor | Rejected. The same native work, plus a bridge and a second JS runtime competing with the router page for RAM. |
| GeckoView / bundled Chromium | Rejected. +40–80 MB, and still no TLS 1.0 hook. |

One Activity (`android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|uiMode"`, so a rotation or theme switch never reloads the router page). A Compose UI shell. One router `WebView`, plus child WebViews for `window.open`.

## 3. Transport: an in-app proxy (desktop design, ported)
### 3.1 Wiring the WebView
- **`ProxyController.setProxyOverride`** with `ProxyConfig.Builder().addProxyRule("127.0.0.1:<port>").removeImplicitRules()`, and **never `addDirect()`**. It fails closed.
- `setProxyOverride` is process-wide. **The proxy and its registration live in an `Application`-scoped singleton.** Every `loadUrl` waits on a `CompletableDeferred` that the override's completion callback completes.
- A WebView without `PROXY_OVERRIDE` gets a friendly "update Android System WebView" screen and loads nothing.
- **`shouldInterceptRequest` is only a fast pre-filter:** reject non-http(s) schemes and *public IP literals*. Hostnames pass through to the proxy, which is the single authority: resolve once, then dial. No DNS lookups on WebView threads.
- `shouldInterceptRequest` as the transport is rejected (no POST bodies, no 3xx, Set-Cookie not applied, no 401, no WebSockets), the same as `protocol.handle` on desktop.

### 3.2 The proxy (Kotlin; blocking sockets on a bounded pool)
- **Scope:**
  - resolve once (A+AAAA) through the bound network (§3.5);
  - normalise IPv4-mapped IPv6;
  - **in scope:** RFC 1918, 100.64/10, fc00::/7 — **dial the validated IP**;
  - **out of scope:** 169.254/16 and fe80::/10 (APIPA is detected from `LinkProperties`, never dialled), and loopback except in test builds.
- **`CONNECT` to a private target:** read the first byte. `0x16` → TLS MITM (downstream §3.3, upstream §3.4), then a raw pipe. Anything else → a raw TCP pipe (ws://).
- **Absolute-form HTTP to a private target:** forward it. The rules are explicit and each has a JVM unit test:
  - byte-level header parsing (ISO-8859-1, never UTF-8), lenient with quirky servers;
  - strip `Proxy-Authorization`, `Proxy-Connection`, the hop-by-hop request headers and every header named in `Connection:`;
  - no keep-alive upstream;
  - strip hop-by-hop response headers;
  - keep multi-value headers;
  - body framing: HEAD/204/304 have no body, then `Content-Length`, then `chunked`, then EOF-on-close; `100 Continue` passes through;
  - never follow redirects.
- **Public targets: blocked at once** (an immediate 403, never a 3 s stall). This is strict LAN-only, like desktop Legacy. Public CSS/fonts are a later opt-in.
- **Proxy auth (a hard M0 gate):**
  - The proxy answers 407 with `Proxy-Authenticate: Basic realm="<per-launch random token>"`.
  - `onReceivedHttpAuthRequest(host, realm)` supplies the per-launch credential **only** when `host` is `127.0.0.1` (or `127.0.0.1:<port>`; the exact format is pinned in M0) **and** `realm == proxyRealm`.
  - Every other callback is router auth (§7).
  - M0 must show that this works for both CONNECT and forward HTTP, that Chromium doesn't loop after a rejection, and that router 401s never collide with it.
  - **There is no unauthenticated fallback.** On Android 17+, loopback is exempt from `ACCESS_LOCAL_NETWORK`, so an open proxy would let any app reach the LAN. If M0 fails this gate, we stop and redesign before M1.
- **Sockets:** 64 KB buffers; connect + read timeouts on every non-upgraded socket; when either side half-closes or errors, both sides are cancelled together. That way a hung router can't exhaust the pool.

### 3.3 Downstream TLS (WebView ↔ proxy on loopback)
- **Bouncy Castle `bctls` `TlsServerProtocol`** in blocking mode over a `PushbackInputStream` that holds the peeked byte. It's the same library as upstream, works the same on API 24–37, and avoids Conscrypt's `createSocket(Socket, InputStream, …)` (broken before API 29).
- TLS 1.2/1.3 with ECDHE + AES-GCM, using `JcaTlsCrypto` on the platform primitives.

### 3.4 Upstream TLS (proxy → router): `bctls` lightweight API
- `TlsClientProtocol` + a custom `DefaultTlsClient` on **`JcaTlsCryptoProvider`**. Fall back to `BcTlsCrypto` only for a primitive the platform lacks (e.g. 3DES on some API level; checked in M0).
- **Not** `BouncyCastleJsseProvider`: no JCA provider registration at all, so no collision with Android's built-in "BC". Shrinks well under R8.
- **Full ClientHello control:** `getProtocolVersions`, `getCipherSuites`, `getClientExtensions` (SNI on/off), and **`notifySecureRenegotiation` overridden to accept a server without RFC 5746** (the HG531 has none).
- **The ladder is the same as desktop:** 3 s per rung; the winner is cached per `(ip, port)` and dropped on failure.
  1. 1.0–1.2
  2. 1.0 only
  3. 1.0 compact (`AES256-SHA:AES128-SHA:DES-CBC3-SHA`, no SNI)
  4. 1.2–1.3, only after an explicit `protocol_version` alert
- No IP literal as SNI. The upstream cert is not verified. Its raw DER (even if malformed) goes to diagnostics and to the TOFU pin (§7).
- **Sign-in pin:** the proxy holds a map `(ip, port) → expected cert SHA-256`. The sign-in orchestrator arms it from authorisation until sign-in finishes, like the desktop `session.ts`. A mismatching upstream is refused while the pin is armed.
- **Size:** measured in M0 after R8. Budget 4–7 MB for BC. If the APK exceeds the §10 budget, replace `bcpkix` with a small DER minter over the platform `KeyPairGenerator`/`Signature`.

### 3.5 Network binding
- **Network tracking:** a `NetworkCallback` for `TRANSPORT_WIFI`/`TRANSPORT_ETHERNET` that **removes** `NET_CAPABILITY_INTERNET` and `NET_CAPABILITY_VALIDATED` from the request, so a "no internet" router still counts. VPN networks are excluded. No deprecated `allNetworks`.
- **Choosing the network for a target:**
  1. the non-VPN Wi-Fi/Ethernet network whose prefix contains the target IP;
  2. otherwise the non-VPN Wi-Fi/Ethernet network with a default route (this covers bridged modems on routed private subnets, e.g. 192.168.100.1 behind a 192.168.1.0/24 router);
  3. otherwise an explicit "no Wi-Fi/Ethernet" error.
- **Dialing:** every upstream socket goes through that network's `bindSocket`/`socketFactory`; hostnames resolve through `network.getAllByName`. No `bindProcessToNetwork`.
- **Always-on VPN lockdown:** `bindSocket` → `EPERM`/`SocketException` shows an ar/en screen: "Your VPN is blocking local network access".
- **Local-network permission:** on API 37+, check `ACCESS_LOCAL_NETWORK` *before* any probe or dial. If it's denied, show the permission prompt or explanation, never 9 s of ladder timeouts.
  - Test on API 36 with `adb shell am compat enable RESTRICT_LOCAL_NETWORK`.
  - Fill in the Play policy declaration.
- **Private DNS (strict DoT)** may not resolve `*.home` names. IP literals are the default everywhere, and the diagnostics say why a name failed.

### 3.6 Certificates
- A fresh in-memory CA per process. It's never written to disk and never installed. The proxy keeps a `host → leaf DER` map of the leaves it minted.
- **`onReceivedSslError`:**
  - `proceed()` **only** if `Uri.parse(error.url).host` has a minted leaf **and** the error's certificate DER is byte-equal to it;
  - the DER comes from `SslCertificate.getX509Certificate()` (API 29+) or the `saveState` bundle (API 24–28), null-safe;
  - everything else gets `cancel()`.
- **wss://:** Chromium applies the main frame's allowed cert exception to same-host subresources and WebSockets. M0 verifies main frame, subresources, framesets and wss://. If wss:// fails, it's documented as a known limitation (none of our routers use it).
- **Play risk (Neon #3):** a Play Console **internal-track upload + pre-launch report runs in M1**, before the UI is built, to see whether the scanner accepts the conditional `proceed()`. If Play rejects it, the GitHub APK stays the main channel and we argue an appeal with the documented design. Play is the secondary channel anyway.

## 4. Router discovery (start screen)
- Gateways come from the tracked networks' `LinkProperties` routes. This needs no location permission.
- Probe the gateway plus `.1`, `.254`, `.250` over http/https (8080/8443 on demand) with short timeouts, through the bound sockets.
- Recents and manual IP/host entry.
- **No SSID/BSSID** by default. Errors: Wi-Fi off, mobile data only, APIPA, wrong subnet, unreachable, VPN lockdown, local-network permission denied.

## 5. Security
- **Navigation:** `shouldOverrideUrlLoading` allows only `http`/`https`. `intent://`, `file://`, `content://`, `javascript:`, `android-app://` and the rest are rejected.
  - Public http(s) links ask for confirmation, then open in the system browser.
  - The proxy is the final authority.
- **WebView settings:**
  - JS on; file/content access off; no universal/file-URL access.
  - **No `addJavascriptInterface`.**
  - Geolocation off; `onPermissionRequest` → deny; Safe Browsing off.
  - Service workers blocked via `ServiceWorkerControllerCompat`.
  - Mixed content in compatibility mode.
  - `useWideViewPort` + `loadWithOverviewMode` + pinch zoom (`builtInZoomControls=true`, `displayZoomControls=false`), because router pages are desktop-width.
  - `setSupportMultipleWindows(true)`. Child WebViews get the same client, shims and policy, and are `destroy()`ed on close.
- **The session is wiped before use:** on startup, **awaited before the first router load**, and again when a router is closed or switched. The wipe is:
  - `CookieManager.removeAllCookies` + `flush`;
  - `WebStorage.deleteAllData`;
  - `WebViewDatabase.clearHttpAuthUsernamePassword` + `clearFormData`;
  - `clearCache(true)` and `clearHistory`.
  - Startup-time wiping covers SIGKILL on low-RAM phones, where no exit hook runs.
- **Cleartext** is allowed in the manifest. The proxy's scope rules are the fence.
- **Backups:** `allowBackup="false"` + `fullBackupContent` + **`dataExtractionRules`**, which exclude the vault from both cloud backup and device transfer.
- **Downloads:** `DownloadListener` → the app re-fetches the **GET** URL through its own proxy dialer with the WebView's cookies for that origin, and saves through **SAF `ACTION_CREATE_DOCUMENT`** on every API level (no storage permission).
  - **POST-backed downloads** (a form submit returning an attachment) can't be replayed. M3 checks how the HG531 and ZyXEL export their config. If they POST, a document-start helper turns that form into a fetch → blob, saved through SAF. Otherwise it's documented as a v1 limitation.
  - `blob:` transfers are capped (e.g. 32 MB) to avoid OOM.
- **Uploads:** `onShowFileChooser` → the SAF picker.
- No telemetry and no crash uploads. Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_LOCAL_NETWORK` when the SDK has it. Fine location is requested only if the user opts into BSSID binding (§7).

## 6. IE shims
- The same additive shims as desktop.
- Injected through `WebViewCompat.addDocumentStartJavaScript`, all frames, origin rules `*`. Only private origins can load anyway.
- Fallback without `DOCUMENT_START_SCRIPT`: `evaluateJavascript` at `onPageStarted`, best effort.
- Never a truthy `document.all`, never `ActiveXObject`.
- The JS is extracted from `browser/` by `tools/copy-assets` (§7), with a drift check.

## 7. Auto sign-in parity
- **Models:** HG531 form, ZyXEL Web-Based Configurator SPA, the generic form, and HTTP 401.
  - The desktop models are TypeScript modules with template functions, so **`tools/copy-assets` runs them (node + esbuild/tsx, reading `browser/` only) and emits a deterministic `assets/signin/models.json`**: `probeScript`/`observeScript`/`verifyStateScript` as templates with an `{{ORIGIN}}` placeholder, plus `submitFunction` and `loginFormShownScript` as constants.
  - A drift check fails the build if `browser/` has changed since the last copy.
- **The Kotlin orchestrator** mirrors `session.ts` + `policy.ts`:
  - polls about every 150 ms (up to 20 s for a known SPA);
  - one attempt per open;
  - verified success before "signed in automatically";
  - one "not supported" toast per open.
- **Probes** are credential-free `evaluateJavascript` calls in the main frame.
- **The credential channel** (no credentials in any script source, none on `window`):
  1. When a saved router opens, a document-start helper is registered for that router's host on **both** `http://<host>[:port]` and `https://<host>[:port]` (because the HG531 and ZyXEL both redirect http → https). It returns at once in subframes.
     - The helper holds the constant `submitFunction` and adds a **capture-phase** `message` listener at document start.
     - Its `ScriptHandler` is removed when the router is closed.
  2. The app creates `WebViewCompat.createWebMessageChannel(webView)` and sends `WebMessageCompat(nonce, [port2])` with `postWebMessage(..., targetOrigin = the exact committed origin)`. Chromium delivers it only to a main frame with that origin.
  3. The helper accepts only `e.data === nonce && e.ports.length === 1 && e.source === null`. It calls `stopImmediatePropagation()` and removes its window listener.
  4. From there everything runs **only over the private MessagePort**: the app sends `{user, password, origin}`; the helper re-checks top/origin, awaits the (possibly async) `submitFunction`, and posts back the verdict (`ok | origin | dom | disabled`). Then it closes the port.
  5. Fallback without `CREATE_WEB_MESSAGE_CHANNEL`/`POST_WEB_MESSAGE`: no auto sign-in, manual only.
- **Verification on Android** (WebView has no `webRequest.onCompleted`):
  - full-page logins: the next `onPageFinished` on the target origin with `loginFormShownScript` false is success. `onReceivedHttpError` (≥ 400) or `onReceivedError` on the main frame is failure.
  - SPAs: `verifyStateScript` polling, as on desktop.
- **HTTP 401:** `onReceivedHttpAuthRequest` for a router host → `handler.proceed(user, pass)` once per open. A **second** challenge for the same host in that open means a wrong password: fail, never retry, and show the dialog. Never `useHttpAuthUsernamePassword`/`setHttpAuthUsernamePassword`.
- **Vault:**
  - AES-256-GCM in the Android Keystore; TEE by default. StrongBox (API 28+) is tried inside a try/catch with a TEE fallback.
  - Random 12-byte IV; AAD = router id.
  - No `setUserAuthenticationRequired`.
  - Any Keystore/decrypt error → the entry is dropped and the user re-enters the password.
  - Never logged.
- **TOFU binding:**
  - **https** (the HG531 and ZyXEL after their redirects): the upstream cert SHA-256, plus the in-flight pin of §3.4.
  - **plain-http-only routers:** many Egyptian routers share 192.168.1.1, the subnet and the firmware, so without L2 identity silent auto-submit could hand the home password to a café's identical router.
    - Default: **a one-tap "Sign in to <name>?" confirmation every session.** The page fingerprint (the model id + stable login-page markers) is a secondary tamper check.
    - Silent auto-submit unlocks only if the user opts into **BSSID binding**: fine location, read via `NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)` → `WifiInfo`; only a salted hash is stored.

## 8. UI (matching the desktop design)
- Tokens: `docs/design-handoff/tokens.json` → `tools/tokens-to-kotlin` → `theme/Tokens.kt`. Both themes; light by default; Dark and Match-system one tap away.
- **Screens** adapted from the boards (Onboarding, Loading, Routers, Final, Flow):
  - onboarding, with the local-network permission explained;
  - start: detected routers, recents, manual entry;
  - connecting, with a friendly ladder status;
  - router view: a compact top bar with the host chip, a legacy-connection badge, back/reload/menu;
  - a diagnostics bottom sheet (TLS version, cipher, cert issues, shims, "Copy sanitized diagnostics");
  - saved routers; settings; about.
- Glass: `RenderEffect` blur on API 31+, a translucent solid fill below that. Respects "remove animations".
- **Router art:** frames pre-rendered from the **same real 3D models** as desktop. It's a drag-to-rotate turntable that decodes at most 2 frames at a time at ≤ 384×384. On a device where `ActivityManager.isLowRamDevice` is true, it's a single static WebP.
- Arabic (RTL) + English from day one. Arabic follows the system locale.

## 9. Minimum Android version: `minSdk 24` (argued; Neon suggested 26)
- Why 24:
  - The owner's line is "it must work on weak, old hardware" (desktop ships a Windows 7 build for that reason).
  - Android 7 is a small share worldwide, but a larger one among hand-me-down phones in Egypt, which are exactly the target users.
  - The extra cost is small and bounded:
    - WebView 119 (frozen) still has `PROXY_OVERRIDE`, `DOCUMENT_START_SCRIPT`, `POST_WEB_MESSAGE` and `CREATE_WEB_MESSAGE_CHANNEL`. All are checked at runtime.
    - It only loads LAN pages through our proxy, so an unpatched engine is far less exposed than a browser.
    - API 24–25 render in-process (no `onRenderProcessGone`); a renderer crash kills the app, which then restarts cleanly.
    - API 24–28 cert DER comes via `saveState` (already handled).
    - Downstream TLS no longer uses Conscrypt.
- Guard: an M0 emulator run on API 24 must pass the HG531 mock flow. If API 24 needs more than about a day of special work, we raise minSdk to 26 and tell the owner.
- `targetSdk` = the current Play requirement.

## 10. Size and RAM targets (1–2 GB phones, Android Go)
- **APK:** one universal APK (no native libs), **≤ 12 MB**, aiming at ≤ 10. R8 full mode + resource shrinking. **A release-minified (R8) TLS 1.0 handshake test is part of the gate**, because R8 can break release-only code paths.
- **RAM:** app process < 120 MB PSS on the start screen; app + renderer < 250 MB with the HG531 page open. Measured with `dumpsys meminfo` on an API 27 Go emulator (2 GB) and on the owner's phone.
- Buffers: 64 KB pipes and a bounded pool. Child WebViews are destroyed on close.

## 11. Distribution
- **One signing identity from day one:**
  - The owner generates the release key locally (never committed).
  - The same key is later enrolled in Play App Signing (PEPK, "use my own key"), so GitHub and Play builds upgrade into each other.
  - F-Droid, if ever, means reproducible builds that keep the upstream signature.
- **The package id is an owner decision:**
  - Proposed: `io.github.engmohamedhosny.routerpage` (owned through the GitHub account).
  - `page.router.*` only if he owns the domain.
- **Android developer verification:**
  - It's enforced in pilot countries now and rolls out globally in 2027.
  - **The owner registers the developer identity and the package/key at M0–M1, not M4**, so GitHub APKs install without the unverified-app friction.
- **Order of channels:**
  1. A signed APK on GitHub Releases + an Arabic install guide.
  2. The Play Store (AAB, Data safety: no data collected, ar/en listing, review notes on the conditional `onReceivedSslError` and the LAN-only proxy).

## 12. Repo layout (`mobile-app/` only)
```
mobile-app/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml
  app/src/main/java/<pkg>/
    App.kt          Application: proxy + ProxyController singleton
    proxy/          ProxyServer, ConnectHandler, ForwardHandler, HttpFraming, Scope, TlsLadder, DownstreamTls, EphemeralCa, NetworkBinder, SignInPin
    web/            RouterWebView, RouterClient (ssl/auth/policy), Shims, Downloads, SessionWipe
    signin/         ModelAssets, Orchestrator, Policy, CredentialChannel, Vault, Binding
    discovery/      NetworkTracker, Gateways, Prober
    ui/             theme/Tokens.kt, screens/*, components/*
  app/src/main/assets/{compat,signin}/   (generated from browser/, with a drift check)
  app/src/test/            JVM unit tests + JVM mock routers
  app/src/androidTest/     instrumented tests
  tools/                   copy-assets, tokens-to-kotlin, measure-ram, router-smoke
```

## 13. Testing
- **JVM unit tests:**
  - scope, including the 169.254/fe80 refusals;
  - the ladder with fake timers;
  - CA/leaf minting;
  - HTTP framing (every rule in §3.2);
  - header stripping;
  - the TOFU and sign-in pin;
  - sign-in policy;
  - the credential channel's handshake rules.
- **JVM mock routers (Kotlin, using bctls on the server side):**
  - TLS 1.0 only + AES256-SHA + expired cert + **no RFC 5746**;
  - the TLS 1.3 blackhole;
  - 307 → https;
  - a Huawei-like challenge login;
  - Basic/Digest;
  - a frameset;
  - malformed headers;
  - chunked / EOF / HEAD / 204 / 304 bodies;
  - a WebSocket;
  - a GET and a POST attachment.
- **Instrumented tests:** emulators on API 24 and API 35/36, once per milestone. The WebView loads the mock through the proxy. Checked:
  - proxy auth;
  - the cert hook (main frame, subresources, frameset, wss);
  - auto sign-in against the mock HG531 and the mock ZyXEL;
  - public navigation blocked;
  - 401 right/wrong;
  - downloads;
  - the session wipe;
  - `RESTRICT_LOCAL_NETWORK` on API 36.
- **CI guards:** the BC TLS 1.0 / no-RI handshake in a **release-minified** build.
- **Real routers are READ-ONLY for automation:**
  - `tools/router-smoke` (the JVM on the dev PC, and the app's debug "smoke" entry on a phone over adb) does a GET of the HG531 login page + the challenge XHR, and a GET of the ZyXEL login page.
  - **No logins, no submits.** The owner tests sign-in by hand, with the wrong password once only (`docs/mobile/signin-manual-test.md`).
- **Test budget:** implementers run targeted `--tests` while they work, and at the end one `testDebugUnitTest` + their touched instrumented classes, with summarised output. The orchestrator runs the full gate once after merge: `testDebugUnitTest`, `connectedDebugAndroidTest`, `lint`, the release-minified TLS test, and the router smoke.

## 14. Milestones
- **M0 (spike; hard gates):**
  - a bare app with ProxyController + `removeImplicitRules`, the bctls ladder rung 1 + no-RI, bctls downstream with the peeked byte, the ephemeral CA, and the conditional `onReceivedSslError`;
  - the HG531 login page renders on the API 24 and API 36 emulators (against the mock) and on the owner's phone (the real HG531, read-only).
  - **Gates:**
    - the proxy 407 realm auth works (else stop);
    - the `postWebMessage` + MessageChannel handshake works for `http://IP` and `https://IP` origins;
    - wss and subresource cert behaviour;
    - 3DES on `JcaTlsCrypto`;
    - the APK size after R8;
    - API 24 effort.
  - The owner starts developer verification and picks the package id.
- **M1:** the production proxy (framing, the full ladder, scope, network binding, VPN lockdown, local-network permission, auth, the sign-in pin), the cert policy, the security settings + session wipe, the JVM mock suite + security tests, and **a Play internal-track pre-launch scan**.
- **M2:** UI shell + tokens + start screen (discovery, recents, manual), error screens, diagnostics, ar/en, router art.
- **M3:** auto sign-in (generated model assets, the credential channel, the vault, TOFU/BSSID opt-in), shims, popups, downloads (GET + the POST decision), uploads.
- **M4:** RAM/size pass, the signed APK, the Arabic install guide, the release. Then Play.

## 15. Round 1 resolutions (Neon, 2026-11-27)
| # | Objection | Resolution |
|---|---|---|
| 1 | No port/isProxy in `onReceivedHttpAuthRequest`; the no-auth fallback is unsafe on Android 17 | Accepted: realm-token match, no fallback, a hard M0 gate (§3.2) |
| 2 | `postWebMessage` is one-way and exposed on `window`; exact-origin scoping breaks http→https | Accepted: MessageChannel handshake, http+https host scoping (§7) |
| 3 | Play scanner risk; wss | Accepted: Play internal-track scan in M1; host+DER binding; wss tested in M0 (§3.6) |
| 4 | Subnet-only network choice, no-internet Wi-Fi, VPN lockdown, silent local-network drops | Accepted (§3.5) |
| 5 | Conscrypt `createSocket(…, InputStream, …)` before API 29 | Accepted: bctls `TlsServerProtocol` downstream (§3.3) |
| 6 | `removeImplicitRules`, no `addDirect`, await the override, app scope, hostname pre-filter | Accepted (§3.1) |
| 7 | BCJSSE traps (provider name, no-RI, size) | Accepted: bctls lightweight API + `JcaTlsCrypto`, no-RI override, size budget raised, R8 test (§3.4, §10) |
| 8 | Plain-http TOFU collides across identical routers | Accepted: per-session confirmation, BSSID opt-in (§7) |
| 9 | Sign-in pin, Android verification hooks, TS models | Accepted (§3.4, §7) |
| 10 | Developer verification timing; one signing key | Accepted: owner actions at M0–M1 (§11) |
| 11 | Wipe races, D2D backup, schemes | Accepted (§5) |
| 12 | StrongBox fallback; POST downloads; SAF | Accepted (§5, §7) |
| 13 | 169.254 scope; framing; socket leaks | Accepted (§3.2) |
| 14 | Turntable RAM, zoom/rotation, onRenderProcessGone API, window.open | Accepted (§2, §5, §8) |
| Q5 | minSdk 26 | **Argued for 24**, with a bounded-cost guard (§9) |

## 16. Round 2 (AGREED), minor items folded in
1. **Downstream TLS** is pinned to TLS 1.2 only, with `TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256` and EC P-256 leaves (`SHA256withECDSA`).
   - Renegotiation is off. ALPN offers `http/1.1` only (never `h2`).
   - One reader and one writer thread per connection after the handshake.
   - A pipe is aborted by closing the underlying `Socket`, never by calling `close()` on the TLS protocol from another thread.
2. **Credential helper:**
   - The document-start closure holds the map of all model submit functions plus the nonce, and captures `Event.prototype.stopImmediatePropagation` at document start.
   - It replies `ready` on its port after the handshake.
   - The app sends `{modelId, user, password, origin}` only after `ready` (1 s timeout; no `ready` = skipped, not failed).
3. **`configChanges`** excludes `locale` and `density`, so RTL/LTR and resources reload correctly.
4. **API parity:**
   - Opt-in BSSID uses `WifiManager.connectionInfo` on API 24–30.
   - `javaScriptCanOpenWindowsAutomatically = true`.
   - The 401 path arms the https upstream pin and verifies with a clean `onPageFinished` (no main-frame error ≥ 400, no second challenge).
5. **Proxy 407:** answer with `Connection: close`, and cap consecutive proxy-auth callbacks, so Chromium can't loop.

## 17. Platform research corrections (`docs/mobile/platform-research.md`, 2026-11-27)
- **§3.2:** WebView passes `host == "127.0.0.1"` with **no port**. WebSockets never call `onReceivedHttpAuthRequest`; they ride the HTTP auth cache warmed by the main frame. M0 checks ws/wss after the main frame.
- **§3.5 / §5 / §13:**
  - `ACCESS_LOCAL_NETWORK` (NEARBY_DEVICES group) is enforced only at targetSdk ≥ 37 (Android 17). **We don't declare or request it while targetSdk ≤ 36.** The runtime request and the Play declaration (due 2027-08-25) come with the move to targetSdk 37.
  - A denial drops TCP silently, as assumed.
  - The Android 16 `RESTRICT_LOCAL_NETWORK` test is replaced by an API 37 + targetSdk 37 test when we adopt 37.
- **§6 / §9:** pin `androidx.webkit:1.18.0`. WebView 119 (the last for API 24/25) covers every feature we need; the highest requirement is DOCUMENT_START_SCRIPT at WebView 101. minSdk 24 stands.
- **§3.6:** Play FAQ 7071387 explicitly accepts a conditional `proceed()` when the cert "meets your expectations". The M1 internal-track scan stays as a check.
- **§7:** targeting API 37 needs a Play declaration for `ACCESS_FINE_LOCATION`. The BSSID opt-in may be left out of Play builds; decide at M3.
- **§11:**
  - Developer verification reaches Egypt and direct APK installs in the global rollout that starts January 2027 (API 26+ certified devices). adb installs are exempt.
  - The free Limited Distribution account (50 devices) doesn't fit GitHub Releases. **The owner should open a Google Play Console account ($25 once)**, which registers both Play and off-Play apps.

## 18. HTTP auth cache gate (debate round 3, AGREED 2026-11-28)
**Problem:** Chromium's in-memory HttpAuthCache keeps Basic/Digest credentials after the session wipe or Forget, so a reopened 401 router gets the old credentials with no challenge, bypassing §7.

**Rejected:** WebView Multi-Profile. A profile loaded in the process can't be deleted (`kInUse`), so every open would leak RAM; it also needs WebView ≥ 119 multi-process (not API 24–25) and breaks the CookieManager/WebStorage/popup defaults.

**The fix, one mechanism for API 24–37, in the proxy:**
- **Two sets, in memory only:**
  - `hostsWithAuthCache` holds the hosts that challenged in this process. The app reports a host in `onReceivedHttpAuthRequest` before answering; the plain-http forward path also self-registers on `401` + `WWW-Authenticate: Basic|Digest`.
  - `authArmed` holds the hosts the current session has authorized.
  - Both are keyed by the **canonical bare host**: lowercase, no port, IPv6 without brackets.
- **Arming:** every answer path (auto sign-in, the manual dialog including after a wrong-password disarm, "allow and update") calls `proxy.armAuth(host)` BEFORE `handler.proceed`.
- **Disarming:** clear the host from `authArmed` and call `proxy.closeTunnels(host)` (active + idle, every port) on any of:
  - closing the tab;
  - Forget;
  - switching routers;
  - a wrong-password outcome;
  - a session wipe.
- **Fast path, unchanged:** a host not in `hostsWithAuthCache`, or armed, gets a raw MITM pipe. HG531/ZyXEL form logins never touch the codec.
- **Unarmed 401 hosts:**
  - Strip `Authorization` only when its scheme is `Basic`/`Digest`; Bearer and other schemes pass.
  - Plain http does this in `ForwardHandler`.
  - On https, the decrypted legs go through `HttpFraming` for EVERY request on the connection.
  - Strip existing `Connection`/`Keep-Alive` tokens and inject `Connection: close` on the request and on the final non-1xx response. Requests with `Upgrade` don't get it on the request, and `101` hands off to the raw pipe.
- **Why it works:** the router sees no credentials and answers 401. Chromium evicts the rejected cached identity (`InvalidateRejectedAuthFromCache`) and calls `onReceivedHttpAuthRequest`, so §7 applies again.
- **Tests:**
  - JVM: the strip rules (Bearer kept, case/whitespace), per-request inspection on keep-alive, `closeTunnels`, the arming order.
  - Instrumented, on the mock Basic + Digest routers over http and https, API 24 + 36:
    - right password → close/Forget → reopen gets a fresh challenge;
    - keep-alive `GET /` then `/admin`;
    - http→https redirect landing on a 401;
    - a non-standard port;
    - a wrong password is still exactly one attempt.
