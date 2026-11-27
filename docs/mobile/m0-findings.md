# M0 findings: the Android spike (2026-11-27)

The AGREED transport of `android-plan.md` works end to end on Android 7.0 and 16, against the mock
routers and against both real routers (read-only). **All seven gates pass.** One M0 item is still
open: the HG531 on the owner's phone.

| # | Gate | Result |
|---|---|---|
| 1 | Proxy 407 realm auth, CONNECT and forward HTTP | **PASS** |
| 2 | `postWebMessage` + MessageChannel handshake, http and https origins | **PASS** |
| 3 | Cert behaviour: main frame, subresources, frameset, `wss://` | **PASS** |
| 4 | 3DES on `JcaTlsCrypto`, API 24 and 36 | **PASS** (`BcTlsCrypto` not needed) |
| 5 | R8 release APK size | **PASS**: 1,641,982 bytes (budget ≤ 12 MB) |
| 6 | API 24 effort | **PASS**: hours, not days; keep `minSdk 24` |
| 7 | Real routers on the emulator, read-only | **PASS** on both routers, both API levels |

## Setup
- AGP 9.5.3, Gradle 9.6.1, Kotlin 2.4.21, compileSdk/targetSdk 36, minSdk 24, JDK 21.0.9 (JBR).
- `androidx.webkit` 1.18.0, Bouncy Castle 1.87 (`bcprov`, `bcpkix`, `bctls`), Compose BOM
  2026.06.01, activity 1.13.0, lifecycle 2.10.0.
- Emulator 36.4.10, headless, software GPU:

| AVD | Image | System WebView |
|---|---|---|
| `rp-api24` | android-24 google_apis x86_64 | 113.0.5672.136 (installed for the test, see below) |
| `rp-api36` | android-36.1 google_apis_playstore x86_64 | 134.0.6998.135 |

- Installed into `F:\Android\Sdk`: `cmdline-tools/latest` and the API 24 system image.
- The AVDs are in `F:\DevCaches\rp-avd` (`ANDROID_AVD_HOME`). The default folder is unusable:
  `%USERPROFILE%\.android\avd` and `F:\Android\avd` are junctions pointing at each other. Left as
  found.
- The emulator reaches the PC's mocks at `10.0.2.2` (the mocks bind `127.0.0.1` only) and the LAN
  through NAT. TCP works; ICMP ping to the router does not.

### The API 24 test WebView
The image ships WebView **53**, which has no `PROXY_OVERRIDE`. Real API 24 phones update WebView
from Play (up to 119). To stand in for them, on this AVD only:
1. AOSP's own prebuilt (`platform/external/chromium-webview`, tag `android-14.0.0_r1`, x86_64,
   minSdk 24) was installed as `com.android.webview`.
2. That package is not an allowed provider on a Google image, so one unused entry
   (`com.google.android.apps.chrome`) in `framework-res.apk`'s `config_webview_packages.xml` was
   renamed to it, in the AVD's writable system overlay (`-writable-system`; some bundled apps were
   deleted there to make room). The SDK image is untouched.

So **API 24 was tested with WebView 113**, not with the stock one. The app's "WebView too old" path
was not exercised on the stock WebView 53.

## Which build ran what
- Gates 1–4 (extras-driven): the **debug** build, `tools/m0-gates.sh <serial> <dir> <scenario>`.
  Changes made after the API 24 runs: the WebView size fix (frames re-run), the keyboard hide and
  logging. The API 36 runs came after the size fix; only logging changed after them.
- The **final release (R8)** APK, on API 24 and 36: `release-http`, `release-https`,
  `release-3des` all load, through TLS 1.0 without RFC 5746 and 3DES.
- Final `./gradlew testDebugUnitTest assembleRelease`: **30 tests, 0 failures**, build successful.
- Afterwards the auth gate was tightened to the exact host (gate 1). For that: `ProxyAuthGateTest`
  (3 pass), `assembleRelease` (same size), and `release-http` + `release-https` on **API 36 only**.

## Gate 1: proxy auth (PASS)
`onReceivedHttpAuthRequest` gets **`host = "127.0.0.1"`, with no port appended**, on WebView 113
and 134 (matching `platform-research.md`). The app matches exactly that string plus the realm.

```
CONNECT   407 for CONNECT (no credential)
          auth challenge host='127.0.0.1' realmMatches=true: supplying the proxy credential
forward   407 for forward (no credential)
          auth challenge host='127.0.0.1' realmMatches=true: supplying the proxy credential
          forward GET http://10.0.2.2:18080/ -> 307
```
- **Deliberately wrong realm** (CONNECT and forward): one callback
  (`realmMatches=false: not the proxy, cancelled`), no second prompt, no loop. https ends in
  `ERR_TUNNEL_CONNECTION_FAILED`; http shows the 407. A later favicon request gets a 407 with no
  new callback.
- **Wrong password:** exactly three supplies, then `proxy credential rejected repeatedly, giving
  up`. No loop. ([screenshot](m0/api24/wrong-proxy-password.png))
- **A router's own 401** arrives as `host='10.0.2.2'`, realm `Mock Router`, over both schemes. It
  never receives the proxy credential.
- Without a credential nothing reaches the router (JVM test).

## Gate 2: credential channel handshake, dummy payload (PASS)
Document-start helper, `createWebMessageChannel`, `postWebMessage(nonce, [port])` to the exact
origin, `ready`, then a round trip over the port.

| Case | `ready` | `e.source === null` | Round trip |
|---|---|---|---|
| `http://IP` | yes | true | `verdict=ok echo=m0-dummy-payload` |
| `https://IP` ([screenshot](m0/api24/channel-https.png)) | yes | true | ok |
| http → 307 → https, both origins registered | yes | true | ok |

Same on API 24 and 36. The page's own capture, bubble and `onmessage` listeners saw only its
control message, never the nonce:
`page-messages=["capture:control","bubble:control","onmessage:control"]`.

Not covered: a frame or page script forging the message (the helper rejects a non-null source), and
a WebView without these features.

## Gate 3: certificates (PASS)
| Item | API 24 | API 36 |
|---|---|---|
| Main frame | ok | ok |
| Script, CSS, XHR on the same port | ok | ok |
| Script from another port, same host | ok | ok |
| Frameset children (same port and other port) | ok | ok |
| `wss://` from the main frame and from both frames | ok | ok |

**`wss://` and proxy auth.** WebView WebSockets never call `onReceivedHttpAuthRequest`
(`platform-research.md`); they depend on the HTTP auth cache being warm. Every `wss`/`ws` check here
ran **after the main frame had loaded** through the proxy (on `load`, or from a frame of a loaded
frameset), and passed on both API levels, through the release build too. No run showed a
credential-less `CONNECT` for a socket. A socket on a cold cache was not tested; a page cannot open
one before it has loaded.

```
ssl error https://10.0.2.2:18443/ primary=3 der=457 (api 24) -> proceed
console: RPTEST summary {"script":"ok","other-port-script":"ok","css":"ok","xhr":"ok","wss":"ok",...}
```
Screenshots: API 24 [page](m0/api24/mock-https.png), [frames](m0/api24/mock-frames.png),
[release 3DES](m0/api24/release-3des.png); API 36 [page](m0/api36/mock-https.png),
[frames](m0/api36/mock-frames.png), [release](m0/api36/release-http.png).

- The DER comparison works with `saveState` on API 24 and `getX509Certificate()` on 36.
- One `onReceivedSslError` per host is enough. Chromium still **rejects each new connection once**
  (`certificate_unknown`) and reconnects using the stored decision. This is why the proxy now does
  the WebView handshake before dialling the router (see deviations).

## Gate 4: 3DES (PASS)
```
JcaTlsCrypto 3des=true aes128cbc=true aes256cbc=true upstream=JcaTlsCrypto     (API 24 and 36)
cipher DESede/CBC/NoPadding provider=AndroidOpenSSL
CONNECT 10.0.2.2:18445 mitm: upstream rung=1 TLS 1.0 TLS_RSA_WITH_3DES_EDE_CBC_SHA rfc5746=false
```
The `BcTlsCrypto` fallback exists in code but never ran.

## Gate 5: size (PASS)
| Measure | Bytes |
|---|---|
| Release APK (R8 full mode, resource shrinking, universal) | **1,641,982** |
| Download size (`apkanalyzer`) | 1,486,055 |
| `classes.dex` (raw / stored in the APK) | 2,794,460 / 1,422,724 |
| Bouncy Castle dex code (`apkanalyzer dex packages` with the R8 mapping) | **594,712** of 2,321,929 (25.6%) |
| of which `crypto` / `math` / `asn1` / `tls` | 170,232 / 167,325 / 116,840 / 116,827 |
| Compose | 1,088,283 |
| Native libraries | 37,392 |
| Debug APK, for reference | 15,275,528 |

- BC's share of the APK is **about 0.36 MB** (its 25.6% applied to the stored dex; an estimate).
- No need to replace `bcpkix` with a hand-written DER minter.
- The only native library is `libandroidx.graphics.path.so` (four ABIs, from Compose). The plan
  assumed none; the APK stays universal.

## Gate 6: API 24 (PASS)
The mock flow, the channel, certificates and the release build pass. Four things needed work:

| Problem on API 24 | Fix | Effort |
|---|---|---|
| AES-GCM `Cipher.getOutputSize(32)` returns **32** when decrypting (exact: 16). bctls puts that number into the record's associated data, so every received GCM record failed with `BAD_DECRYPT` | `PlatformTlsCrypto`: `JcaTlsCrypto` with exact GCM sizes | the main item, a few hours |
| No X25519. bctls' server picks the client's first curve without asking the provider | P-256 forced downstream; X25519 offered upstream only if keys can be generated | small |
| First use of BC is slow (4–9 s seen in the debug build) and made rung 1 "time out" | The rung timeout now measures the router's silence | small |
| `java.util.Base64` is API 26 | Kotlin's `Base64` | trivial |

The GCM bug matters beyond the loopback side: **the ZyXEL negotiates AES-GCM** upstream, through
the same cipher code, so it would have failed there too.

## Gate 7: real routers, read-only (PASS)
Method: the debug build loaded one URL per router per API level. The only requests were the ones the
page makes by itself on load (inside TLS the proxy does not see them). Nothing was typed or tapped
inside a page, nothing was submitted, no script was injected (no channel probe), no login.

| Router | Handshake | Result |
|---|---|---|
| Huawei HG531, `http://192.168.1.250/` | `forward GET … -> 307`, then **rung 1, TLS 1.1, `TLS_RSA_WITH_AES_256_CBC_SHA`, no RFC 5746**, about 0.4 s | login page renders, title `Login` ([24](m0/api24/real-hg531.png), [36](m0/api36/real-hg531.png)) |
| ZyXEL VMG3625, `https://192.168.1.1/` | rung 1, TLS 1.2, `TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256`, RFC 5746 | redirects to `/login`, renders ([24](m0/api24/real-zyxel.png), [36](m0/api36/real-zyxel.png)) |

- The ZyXEL's `maxcdn.bootstrapcdn.com` font-awesome request was refused at once (public).
- The HG531 handshake time grew to 1.5 s with several connections in parallel: its CPU is the
  limit, so wasted handshakes matter.

**Still open (owner):** the HG531 on a real phone (`android-plan.md` §14).

## Deviations from the plan
1. **Rung timeout.** 3 s limits the TCP connect and each wait for the router's bytes, with a 12 s
   hard cap per rung, instead of 3 s of wall-clock time. Without this, a slow phone caches the
   wrong rung.
2. **WebView handshake first, then the router.** The desktop dials the router first. On Android
   that costs the router a handshake for every connection Chromium rejects and retries.
3. **P-256 only** downstream (the plan did not name a group).
4. **`PlatformTlsCrypto`** wraps the platform GCM cipher (gate 6). Still no JCA provider.
5. **Older Compose and lifecycle:** newer releases require compileSdk 37.
6. **Packaging:** Bouncy Castle's data files are excluded; one copy of its `LICENSE.md` is kept.
7. The release build is signed with the **debug key** and ignores the intent, so the gate script
   types into its field.
8. **No `ACCESS_LOCAL_NETWORK`** in the manifest while targetSdk is 36 (`platform-research.md`;
   the merged release manifest has only `INTERNET`, `ACCESS_NETWORK_STATE` and the AndroidX
   receiver permission). `androidx.webkit` is pinned to 1.18.0.

## Other things found
- **Blank framesets.** A WebView inside Compose's `AndroidView` needs explicit `MATCH_PARENT`;
  without it framesets render at zero height although their scripts run. Fixed. Keep it in M2.
- **WebView 134 calls Google from router pages** (`content-autofill.googleapis.com`). The proxy
  refuses it as public. M1 should consider switching that off at the source too.
- **Emulator network artifact.** When a server sends and closes at once, parallel connections
  sometimes lose the last byte: plain `nc` from the emulator shell saw it in 7 of 320 fetches
  (none sequentially, none on the PC; 2000 parallel requests through the proxy on the JVM were all
  complete). On a gate run it shows as one `ERR_CONTENT_LENGTH_MISMATCH`. Not an app bug.
- **Freshly booted API 36 image (twice):** the first scenarios failed while the system was still
  busy. The second time the log showed `ANR … failed to complete startup` for the app, and for
  Photos and the Play Store, with the WebView update service timing out on its relro file. Both
  passed on one re-run once load had dropped. Separately, Gboard's first appearance garbled one
  typed address.
- Debug screen only: on API 24 the keyboard stays up after Go.

## Left for M1
- Full HTTP framing rules and their tests (`ForwardHandler` TODOs: chunked request bodies,
  `Expect`, malformed headers; trailers are dropped).
- Network binding, VPN lockdown, local-network permission, the sign-in pin.
- An error page when the router handshake fails (today the connection just closes).
- A `shouldInterceptRequest` pre-filter, child windows, `onRenderProcessGone`.
- WebView start-up runs on the main thread in `Application.onCreate` (the feature check loads the
  provider). On a slow phone consider `WebViewCompat.startUpWebView`.
- Release logging: hosts, ciphers and paths are still logged.
- Idle timeout for upgraded (WebSocket) pipes.
