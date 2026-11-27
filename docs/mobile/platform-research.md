# Android Platform Research (Router Page)

Verified against primary sources on **2026-11-27** for [android-plan.md](./android-plan.md). Every claim cites a primary source URL; items without an explicit primary statement are marked clearly.

---

## 1. Local network permission

### Short answer
- **Permission name & enforcement:** `android.permission.ACCESS_LOCAL_NETWORK`, enforced starting in **Android 17 (API level 37)** for apps with **`targetSdk >= 37`** (blocked by default). Apps with `targetSdk <= 36` holding `INTERNET` receive an implicit grant; Google explicitly instructs developers **not** to declare or request `ACCESS_LOCAL_NETWORK` while targeting SDK 36 or lower.
- **Permission group:** Part of the existing **`NEARBY_DEVICES`** runtime permission group (pre-granted without re-prompting if the user already granted another `NEARBY_DEVICES` permission such as Bluetooth).
- **Android 16 compat flag (`RESTRICT_LOCAL_NETWORK`):** Now **deprecated**. On Android 16 (API 36), testing used `adb shell am compat enable RESTRICT_LOCAL_NETWORK <package_name>` followed by a **device reboot** (disable with `adb shell am compat disable RESTRICT_LOCAL_NETWORK <package_name>`), and temporarily used `NEARBY_WIFI_DEVICES` rather than `ACCESS_LOCAL_NETWORK`.
- **Loopback (`127.0.0.1` / `::1`) exemption:** Exempt by both Android's local-network definition (broadcast-capable interfaces like Wi-Fi/Ethernet and LAN/CGNAT/link-local/multicast/broadcast ranges only) and AOSP's BPF enforcement (`netd.c` defaults to allow when an `(ifindex, remote_ip)` entry is not in the local-network map). *(Note: Google's developer docs do not contain an explicit sentence mentioning `127.0.0.1` by name; the exemption follows from the documented scope plus the AOSP BPF code.)*
- **Denial behavior:** **TCP** packets are dropped in BPF (`match = DROP`), causing connections to **time out** (not `ECONNREFUSED`; NDK callers can query `android_getnetworkblockedreason(int sockFd)` → `ANDROID_NETWORK_BLOCKED_REASON_LNP`). **UDP** errors and general permission denials typically return **`EPERM`**.
- **WebView traffic:** **Counts against the host app** — WebView local-network traffic inherits the host app's permission state.
- **Google Play policy declaration:** **Required** for apps targeting Android 17+ (API 37+), under a policy update **effective August 25, 2027**. The app must need `ACCESS_LOCAL_NETWORK` for core functionality and submit a Play Console declaration explaining why privacy-preserving device pickers (e.g., `NsdManager` picker) are insufficient.

### Evidence
- **Android 17 enforcement, permission name, group, split-permission model, WebView inheritance, errors, and deprecated Android 16 compat flag:**
  - `ACCESS_LOCAL_NETWORK` enforced for `targetSdk >= 37`; part of `NEARBY_DEVICES` group; apps with `targetSdk <= 36` have implicit access via `INTERNET` and *"don't add `ACCESS_LOCAL_NETWORK` to your manifest or request it at runtime"*; WebView *"will inherit permission state from the host app"*; TCP fails with timeout (detectable via NDK `android_getnetworkblockedreason(int sockFd)` returning `ANDROID_NETWORK_BLOCKED_REASON_LNP`), UDP/general denials return `EPERM`; Android 16 `RESTRICT_LOCAL_NETWORK` + `NEARBY_WIFI_DEVICES` opt-in is deprecated and required a reboot after `adb shell am compat enable RESTRICT_LOCAL_NETWORK <package_name>`.
  - Source: <https://developer.android.com/privacy-and-security/local-network-permission>
- **Local network IP/interface definition (loopback excluded):**
  - Defines a local network as an IP network using a broadcast-capable interface (Wi-Fi or Ethernet, excluding WWAN and VPN) covering IPv4 `169.254.0.0/16`, `100.64.0.0/10`, `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, IPv6 link-local / directly-connected / stub / multi-subnet, multicast (`224.0.0.0/4`, `ff00::/8`), and IPv4 broadcast (`255.255.255.255`). Loopback (`127.0.0.0/8`, `::1`, `lo`) is not included.
  - Source: <https://developer.android.com/privacy-and-security/local-network-definition>
- **AOSP BPF packet-drop & default-allow implementation:**
  - `is_local_net_access_allowed()` performs an LPM lookup in `bpf_local_net_access_map` keyed on `(if_index, remote_ip6, protocol, remote_port)` and returns `v ? *v : true` (default allow for unlisted interfaces/addresses such as `lo` / loopback). When disallowed, `should_block_local_network_packets()` sets `match = DROP`.
  - Source: <https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/main/bpf/progs/netd.c> (`is_local_net_access_allowed`, `should_block_local_network_packets`)
- **Play Console declaration requirement (effective August 25, 2027):**
  - *"Local Network Permission: Restricted to core app functionality when device pickers are insufficient. Apps targeting Android 17 or higher (API 37+) must submit a Play Console declaration to use this permission."*
  - Sources:
    - <https://support.google.com/googleplay/android-developer/answer/16558241?hl=en>
    - <https://support.google.com/googleplay/android-developer/answer/16909972?hl=en>

---

## 2. Android developer verification for sideloaded apps

### Short answer
- **Timeline & Egypt:**
  - **September 30, 2026 (pilot, live):** Enforced in **4 countries — Brazil, Indonesia, Singapore, and Thailand** — on certified Android devices running **Android 8 (API 26) or higher** (delivered via Google Play services), initially **only for 7 participating app stores** (Google Play, Samsung Galaxy Store, HONOR App Market, OPPO App Market, Transsion Palm Store, vivo V-Appstore, Xiaomi GetApps) on phones/tablets. Direct APK sideloading was **not** enforced in the Sept 30 wave.
  - **January 2027 onward (global rollout):** Begins **January 2027** with the same 7 distributors, then gradually expands over several months to **all countries (including Egypt)** and **all installation sources** (including direct APK sideloading and third-party stores) on certified Android 8+ devices.
  - **Egypt** is not in the Sept 30 pilot; it falls under the **2027 global rollout**. Android 7 (API 24–25) devices are outside enforcement (applies to API 26+).
- **Free/hobbyist tier:** **Yes — Limited Distribution Account** (launched August 2026): **$0 fee** and **no government ID**, for students/hobbyists/personal use, capped at **50 authorized devices** (expanded from 20 in Nov 2026) via user invitations. It can be upgraded one-way to a Full Distribution Account, but it is **not usable for public GitHub Releases** beyond 50 devices. Public distribution requires a **Full Distribution Account** ($25 one-time fee in the Android Developer Console) or an existing **Google Play Console** account (which registers both Play and off-Play apps in one place).
- **What the owner must register:** Verified developer identity (government ID for individuals; D-U-N-S number + Search Console website verification for organizations), the app's unique **package name**, and the **SHA-256 certificate fingerprint** of the app's signing key pair (multiple signing keys per package are supported). For existing package names or proof of key ownership, the developer uploads a challenge APK signed with the private key (Play App Signing apps register automatically).
- **Unverified installs on certified devices:** Blocked from new installation and updates by default once enforced. Power users can enable the **Advanced Flow** (one-time setup: enable Developer Mode → confirm not being coached → restart phone and reauthenticate → **24-hour waiting period** → biometric/PIN confirm → enable for 7 days or indefinitely; Developer Mode can then be turned off; installs still show a warning with "Install Anyway").
- **`adb` installs:** **Completely exempt.** `adb install` works for unverified/unregistered APKs with no verification and no 24-hour waiting period.

### Evidence
- **Nov 19, 2026 global expansion announcement (January 2027 start, 7 distributors, gradual expansion to all countries & all install sources, Limited Distribution limit raised from 20 → 50 devices):**
  - Source: <https://developer.android.com/blog/posts/android-developer-verification-2027>
- **Overview, pilot countries, 7 stores, account tiers comparison, Play Console vs Android Developer Console:**
  - Sources:
    - <https://developer.android.com/developer-verification/guides>
    - <https://developer.android.com/developer-verification>
    - <https://support.google.com/android-developer-console/answer/16561738?hl=en>
- **FAQ (API 26+ scope via Play services, Sept 30 excludes direct sideloading, $25 Full Distribution fee, Limited → Full migration, ADB exemption, Advanced Flow steps & 24-hour wait, updates blocked if Advanced Flow disabled):**
  - Source: <https://developer.android.com/developer-verification/guides/faq>
- **Registration fields (package name, SHA-256 certificate fingerprint, signed challenge APK, Play Console automatic registration):**
  - Sources:
    - <https://developer.android.com/developer-verification/guides/android-developer-console>
    - <https://developer.android.com/developer-verification/guides/google-play-console>

---

## 3. `androidx.webkit` features and WebView/Chrome OS cutoffs

### Short answer
- **Latest stable `androidx.webkit` version (as of 2026-11-27):** **`1.18.0`** (released November 18, 2026; latest pre-release is `1.19.0-alpha02`).
- **Feature support matrix:**

| Feature / API | Boundary string | First public stable `androidx.webkit` | Min WebView version (stable) | Notes |
|---|---|---|---|---|
| `PROXY_OVERRIDE` | `"PROXY_OVERRIDE:3"` | **1.1.0** | **WebView 74** | M70–M72 had v1/v2; M73 had `:3` + `DEV_SUFFIX`; M74 shipped `:3` in stable. |
| `ProxyConfig.Builder.removeImplicitRules()` | *(adds `"<-loopback>"` bypass rule)* | **1.1.0** | **WebView 74** | Client-side helper over `PROXY_OVERRIDE`; Chromium `ProxyBypassRules` already supported `<-loopback>` by M72. |
| `PROXY_OVERRIDE_REVERSE_BYPASS` | `"PROXY_OVERRIDE_REVERSE_BYPASS"` | **1.5.0** | **WebView 92** | M89–M91 had `DEV_SUFFIX`; M92 removed `DEV_SUFFIX`. |
| `DOCUMENT_START_SCRIPT` | `"DOCUMENT_START_SCRIPT:1"` | **1.9.0** *(was `@RestrictTo(LIBRARY_GROUP)` in 1.3.0–1.8.0)* | **WebView 101** | M85–M90 had `:1` + `DEV_SUFFIX`; M91–M100 shipped unversioned `"DOCUMENT_START_SCRIPT"`; **M101** shipped `"DOCUMENT_START_SCRIPT:1"`, which public `androidx.webkit 1.9.0+` requires. |
| `CREATE_WEB_MESSAGE_CHANNEL` | `"CREATE_WEB_MESSAGE_CHANNEL"` | **1.0.0** | **Android 6.0 (API 23) framework** *(WebView 68 via support lib on API 21–22)* | `ApiFeature.M`: on API 23+ uses framework `WebView.createWebMessageChannel()` directly regardless of WebView version. |
| `POST_WEB_MESSAGE` | `"POST_WEB_MESSAGE"` | **1.0.0** | **Android 6.0 (API 23) framework** *(WebView 68 via support lib on API 21–22)* | `ApiFeature.M`: on API 23+ uses framework `WebView.postWebMessage()` directly. |
| `WEB_MESSAGE_LISTENER` | `"WEB_MESSAGE_LISTENER"` | **1.3.0** *(was `@RestrictTo(LIBRARY_GROUP)` in 1.2.0)* | **WebView 83** | M79–M81 had `DEV_SUFFIX`; Chrome 82 was skipped; M83 removed `DEV_SUFFIX`. |

- **Last Chrome/WebView versions for older Android releases:**
  - **Android 7.0 / 7.1 (API 24/25):** **Chrome / WebView 119** (`119.0.6045.x`). Chrome 120 raised `default_min_sdk_version` from 24 to 26.
  - **Android 8.0 / 8.1 (API 26/27) & Android 9 (API 28):** **Chrome / WebView 138** (`138.0.7204.x`). Chrome 139 raised `default_min_sdk_version` from 26 to 29.

### Evidence
- **Latest stable `androidx.webkit` (`1.18.0`, Nov 18, 2026) and release notes (`1.1.0`, `1.3.0`, `1.5.0`, `1.9.0`):**
  - <https://developer.android.com/jetpack/androidx/releases/webkit>
  - Google Maven metadata: <https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/maven-metadata.xml>
- **Public API introduction verified in Google Maven sources JARs (`WebViewFeature.java`, `ProxyConfig.java`):**
  - `1.0.0` (`CREATE_WEB_MESSAGE_CHANNEL`, `POST_WEB_MESSAGE`): <https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.0.0/webkit-1.0.0-sources.jar>
  - `1.1.0` (`PROXY_OVERRIDE`, `ProxyConfig.Builder.removeImplicitRules()`): <https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.1.0/webkit-1.1.0-sources.jar>
  - `1.3.0` (`WEB_MESSAGE_LISTENER` unhidden; `DOCUMENT_START_SCRIPT` still `@RestrictTo(LIBRARY_GROUP)`): <https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.3.0/webkit-1.3.0-sources.jar>
  - `1.5.0` (`PROXY_OVERRIDE_REVERSE_BYPASS`): <https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.5.0/webkit-1.5.0-sources.jar>
  - `1.9.0` (`DOCUMENT_START_SCRIPT` unhidden): <https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.9.0/webkit-1.9.0-sources.jar>
- **AndroidX `ApiFeature` types and `ProxyConfig.removeImplicitRules()` (`<-loopback>`):**
  - <https://android.googlesource.com/platform/frameworks/support/+/androidx-main/webkit/webkit/src/main/java/androidx/webkit/internal/WebViewFeatureInternal.java>
  - <https://android.googlesource.com/platform/frameworks/support/+/androidx-main/webkit/webkit/src/main/java/androidx/webkit/ProxyConfig.java>
- **Minimum Chromium WebView milestones (verified in `SupportLibWebViewChromiumFactory.java` & `Features.java` at each release tag):**
  - M68 (`CREATE_WEB_MESSAGE_CHANNEL`, `POST_WEB_MESSAGE`): <https://chromium.googlesource.com/chromium/src/+/refs/tags/68.0.3440.91/android_webview/support_library/java/src/org/chromium/support_lib_glue/SupportLibWebViewChromiumFactory.java>
  - M72 (`<-loopback>` in `ProxyBypassRules`, `kSubtractImplicitBypasses`): <https://chromium.googlesource.com/chromium/src/+/refs/tags/72.0.3626.121/net/proxy_resolution/proxy_bypass_rules.cc> and <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/net/docs/proxy.md>
  - M74 (`PROXY_OVERRIDE:3` without `DEV_SUFFIX`; M73 had `DEV_SUFFIX`): <https://chromium.googlesource.com/chromium/src/+/refs/tags/74.0.3729.157/android_webview/support_library/java/src/org/chromium/support_lib_glue/SupportLibWebViewChromiumFactory.java>
  - M83 (`WEB_MESSAGE_LISTENER` without `DEV_SUFFIX`; M81 had `DEV_SUFFIX`, M82 skipped): <https://chromium.googlesource.com/chromium/src/+/refs/tags/83.0.4103.106/android_webview/support_library/java/src/org/chromium/support_lib_glue/SupportLibWebViewChromiumFactory.java>
  - M92 (`PROXY_OVERRIDE_REVERSE_BYPASS` without `DEV_SUFFIX`; M91 had `DEV_SUFFIX`): <https://chromium.googlesource.com/chromium/src/+/refs/tags/92.0.4515.166/android_webview/support_library/java/src/org/chromium/support_lib_glue/SupportLibWebViewChromiumFactory.java>
  - M101 (`DOCUMENT_START_SCRIPT:1` in stable; M100 had unversioned `"DOCUMENT_START_SCRIPT"`): <https://chromium.googlesource.com/chromium/src/+/refs/tags/101.0.4951.61/android_webview/support_library/boundary_interfaces/src/org/chromium/support_lib_boundary/util/Features.java>
- **Android 7.x and 8.x/9.0 Chrome/WebView cutoffs:**
  - Android 7.0/7.1 sunset at Chrome 119: <https://support.google.com/chrome/thread/243346420/sunsetting-chrome-support-for-android-7-0-nougat?hl=en>
  - Chromium `build/config/android/config.gni` (`default_min_sdk_version = 24` in M119 vs `26` in M120):
    - <https://chromium.googlesource.com/chromium/src/+/refs/tags/119.0.6045.194/build/config/android/config.gni>
    - <https://chromium.googlesource.com/chromium/src/+/refs/tags/120.0.6099.231/build/config/android/config.gni>
  - Android 8.0/8.1 & 9.0 sunset at Chrome 138: <https://support.google.com/chrome/thread/352616098/sunsetting-chrome-support-for-android-8-0-oreo-and-android-9-0-pie?hl=en>
  - Chromium `build/config/android/config.gni` (`default_min_sdk_version = 26` in M138 vs `29` in M139):
    - <https://chromium.googlesource.com/chromium/src/+/refs/tags/138.0.7204.180/build/config/android/config.gni>
    - <https://chromium.googlesource.com/chromium/src/+/refs/tags/139.0.7258.160/build/config/android/config.gni>

---

## 4. Proxy auth in WebView (`onReceivedHttpAuthRequest`)

### Short answer
- **Does `WebViewClient.onReceivedHttpAuthRequest` fire for proxy 407 challenges?**
  - **Yes**, for normal HTTP/HTTPS document and subresource requests routed through a proxy set via `ProxyController`. Chromium's `URLLoader::OnAuthRequired` → `StoragePartitionImpl::OnAuthRequired` → `AwContentBrowserClient::CreateLoginDelegate` → `AwHttpAuthHandler` path handles both server (`401`, `is_proxy == false`) and proxy (`407`, `is_proxy == true`) challenges without filtering out proxies.
  - **Two Chromium edge cases to keep in mind:**
    1. Requests flagged `do_not_prompt_for_login` (e.g., certain credential-less/background requests) return `nullptr` from `AwContentBrowserClient::CreateLoginDelegate` and cancel auth without invoking `onReceivedHttpAuthRequest`.
    2. **WebSocket (`ws://`/`wss://`) handshakes:** In normal WebView operation (`WillInterceptWebSocket` returns `false`), `WebSocketConnectorImpl` passes a null `auth_handler` remote, so `network::WebSocket::WebSocketEventHandler::OnAuthRequired` cancels auth instead of invoking `onReceivedHttpAuthRequest`. A WebSocket through an authenticated proxy therefore relies on Chromium's `HttpAuthCache` already holding the proxy credentials from an earlier HTTP/HTTPS load in the session.
- **What `host` string does `onReceivedHttpAuthRequest` receive?**
  - **Host only, WITHOUT a port** — e.g., `"127.0.0.1"`, **never** `"127.0.0.1:<port>"`.
  - `AwHttpAuthHandler` explicitly extracts `auth_info.challenger.host()` (from `url::SchemeHostPort::host()`) and forwards it unmodified to Java `WebViewClient.onReceivedHttpAuthRequest(view, handler, host, realm)`. Neither `is_proxy` nor the challenger's port is passed to Java.

### Evidence
- **`net::AuthChallengeInfo` and proxy population (`is_proxy`, `challenger` as `url::SchemeHostPort`):**
  - `net/base/auth.h` lines 29–39: `bool is_proxy`, `url::SchemeHostPort challenger`, `std::string realm`.
  - `net/http/http_auth_controller.cc` lines 530–536: `auth_info_->is_proxy = (target_ == HttpAuth::AUTH_PROXY); auth_info_->challenger = auth_scheme_host_port_;`
  - `url/scheme_host_port.h` lines 66, 130: `host()` returns only `host_` (no scheme, no port).
  - Sources:
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/net/base/auth.h>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/net/http/http_auth_controller.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/url/scheme_host_port.h>
- **Network Service → Browser → WebView auth forwarding (`URLLoader` → `StoragePartitionImpl` → `AwContentBrowserClient` → `AwHttpAuthHandler` → `AwContents`):**
  - `services/network/url_loader.cc` lines 1095–1129 (`URLLoader::OnAuthRequired` forwards both server and proxy challenges to `url_loader_network_observer_->OnAuthRequired`).
  - `content/browser/storage_partition_impl.cc` lines 2062–2250 (`StoragePartitionImpl::OnAuthRequired` creates `LoginHandlerDelegate` for both server and proxy challenges).
  - `android_webview/browser/aw_content_browser_client.cc` lines 1005–1027 (`AwContentBrowserClient::CreateLoginDelegate` returns `nullptr` only when `do_not_prompt_for_login` is true; otherwise constructs `AwHttpAuthHandler`).
  - `android_webview/browser/aw_http_auth_handler.cc` lines 28–35, 81–85: `host_(auth_info.challenger.host()), realm_(auth_info.realm)` → `aw_contents->OnReceivedHttpAuthRequest(http_auth_handler_, host_, realm_)`.
  - `android_webview/browser/aw_contents.cc` lines 719–733 and `AwContents.java` lines 4534–4542: forwards `(handler, host, realm)` unmodified to `mContentsClient.onReceivedHttpAuthRequest`.
  - Sources:
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/services/network/url_loader.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/content/browser/storage_partition_impl.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/android_webview/browser/aw_content_browser_client.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/android_webview/browser/aw_http_auth_handler.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/android_webview/browser/aw_contents.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/android_webview/java/src/org/chromium/android_webview/AwContents.java>
- **WebSocket null `auth_handler` behavior:**
  - `android_webview/browser/aw_content_browser_client.cc` lines 1339–1357 (`WillInterceptWebSocket` returns `false` unless `BlockNetworkLoads` is set).
  - `content/browser/websockets/websocket_connector_impl.cc` lines 167–169 (passes `mojo::NullRemote()` for `auth_handler`).
  - `services/network/websocket.cc` lines 544–556 (`if (!impl_->auth_handler_) { *credentials = std::nullopt; return net::OK; }`).
  - Sources:
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/content/browser/websockets/websocket_connector_impl.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/services/network/websocket.cc>

---

## 5. Google Play policy (`onReceivedSslError`, local proxies, TLS MITM)

### Short answer
- **Current wording of the `WebViewClient.onReceivedSslError` alert (`answer/7071387`):** Flags apps with an *"unsafe implementation of the `onReceivedSslError` handler, which makes the app vulnerable to man-in-the-middle attacks"*, citing Content Policy and Developer Distribution Agreement §4.4.
- **Conditional `proceed()` (certificate pinning):** **Explicitly documented as acceptable.** Google's remediation guidance states verbatim: *"invoke `SslErrorHandler.proceed()` whenever the certificate presented by the server meets your expectations, and invoke `SslErrorHandler.cancel()` otherwise"*, warning only that checking `getPrimaryError()` alone is insufficient. (Automated Play scanners can still occasionally false-positive, so the plan's M1 internal-track scan remains prudent.)
- **Local proxy / TLS MITM policies:**
  - **Device and Network Abuse:** Prohibits *"Apps that facilitate proxy services to third parties may only do so in apps where that is the primary, user-facing core purpose of the app"*, and prohibits `WebView` with `addJavascriptInterface` loading untrusted/HTTP URLs. An authenticated, strictly in-app loopback proxy serving only the app's own WebView (and blocking all third-party/public traffic) is **not** a third-party proxy service.
  - **Malware — Phishing:** Covers *"code that intercept the transmission of user credentials in transit"* and sends them to a third party. Because our proxy operates solely on-device for the user's own LAN router with zero off-device transmission, it is not phishing, though human Play reviewers will benefit from clear review notes.
  - **`VpnService` policy:** Not triggered (our architecture does not use `VpnService`).
  - **Bonus finding for §7 (BSSID opt-in):** Under Google Play's **Permissions and APIs that Access Sensitive Information** policy update **effective January 27, 2027**, apps targeting **Android 17+ (API 37+)** requesting `ACCESS_FINE_LOCATION` must submit a Play Console declaration justifying why coarse location or the Android location button is insufficient.

### Evidence
- **WebView SSL Error Handler alert & conditional `proceed()` remediation (exact wording):**
  - *"One or more of your apps contain an unsafe implementation of the `onReceivedSslError` handler, which makes the app vulnerable to man-in-the-middle attacks. An attacker could change the affected WebView's content, read transmitted data (such as login credentials), and execute code inside the app using JavaScript."*
  - *"To correct the issue, please update your apps code to invoke `SslErrorHandler.proceed()` whenever the certificate presented by the server meets your expectations, and invoke `SslErrorHandler.cancel()` otherwise."*
  - *"An app may be flagged if it does not contain sufficient checks for certificate validity; for instance, just checking the return value of `getPrimaryError` is not sufficient to establish the validity of the certificate."*
  - Source: <https://support.google.com/faqs/answer/7071387?hl=en>
- **Device and Network Abuse (third-party proxy services, security vulnerabilities, `addJavascriptInterface` on HTTP):**
  - *"Apps that facilitate proxy services to third parties may only do so in apps where that is the primary, user-facing core purpose of the app."*
  - *"Apps or third party code (for example, SDKs) containing a webview with added JavaScript Interface that loads untrusted web content (for example, http:// URL) or unverified URLs obtained from untrusted sources..."*
  - Sources:
    - <https://support.google.com/googleplay/android-developer/answer/9888379?hl=en>
    - <https://support.google.com/googleplay/android-developer/answer/16559646?hl=en>
- **Malware / Phishing (intercepting credentials in transit):**
  - *"Code that pretends to come from a trustworthy source, requests a user's authentication credentials or billing information, and sends the data to a third-party. This category also applies to code that intercept the transmission of user credentials in transit."*
  - Source: <https://support.google.com/googleplay/android-developer/answer/9888380?hl=en>
- **VpnService policy (not applicable when not extending `VpnService`):**
  - Source: <https://support.google.com/googleplay/android-developer/answer/12564964?hl=en>
- **Location permission (`ACCESS_FINE_LOCATION`) declaration effective January 27, 2027 (for `targetSdk >= 37`):**
  - Source: <https://support.google.com/googleplay/android-developer/answer/16558241?hl=en>

---

## 6. Chromium WebSocket + cert exceptions in Android WebView

### Short answer
- **Yes — for frame-originated `wss://` connections** (main frame, iframes, and `DedicatedWorker`s tied to a creator frame), provided the `wss://` connection hits the **same host** with the **same leaf certificate chain** (same chain SHA-256 fingerprint) and the **exact same `net::Error`** that was allowed via `onReceivedSslError` → `handler.proceed()`.
- **How it works in Chromium:** When `handler.proceed()` succeeds on the main frame, `SSLManager` records `(host, cert_chain_sha256, net_error)` in `AwSSLHostStateDelegate`. A subsequent `wss://` handshake from a frame routes its cert error through `network::WebSocket` → `StoragePartitionImpl::OnSSLCertificateError` → `SSLManager::OnCertError`, which queries `AwSSLHostStateDelegate::QueryPolicy(...)` and immediately calls `ContinueRequest()` → `ContinueSSLRequest()` without re-calling `onReceivedSslError`.
- **Caveats proven by Chromium source:**
  1. **Per-host leaf reuse is required for cache hits:** `AwSSLHostStateDelegate::CertPolicy::Check` checks exact chain SHA-256 fingerprint + exact `net::Error`. (If a new leaf were minted, frame `wss://` would still fall through to `AllowCertificateError` → `onReceivedSslError`, whereas reusing the cached per-host leaf hits the policy cache immediately.)
  2. **SharedWorker / ServiceWorker `wss://` fails unconditionally:** Without a `RenderFrameHost` / `WebContents`, `SSLManager::OnSSLCertificateError` calls `handler->DenyRequest()` before checking `AwSSLHostStateDelegate` (tracked in Chromium issue `41342138`). Not an issue for us because §5 disables Service Workers.
  3. **Proxy 407 dependency (from Q4):** Because WebView WebSockets have no `auth_handler`, `wss://` through our authenticated proxy requires the main frame load to have already populated Chromium's `HttpAuthCache` for the proxy.

### Evidence
- **Recording & querying SSL exceptions in `SSLManager`:**
  - `OnAllowCertificate` (`content/browser/ssl/ssl_manager.cc` lines 75–79): `state_delegate->AllowCert(handler->request_url().GetHost(), *handler->ssl_info().cert.get(), handler->cert_error(), storage_partition);`
  - `SSLManager::OnCertError` (lines 297–309): queries `ssl_host_state_delegate_->QueryPolicy(...)` and calls `handler->ContinueRequest()` on `ALLOWED`.
  - Null `web_contents`/`frame_tree_node` deny path (lines 134–146): denies worker requests lacking a `WebContents` before querying `ssl_host_state_delegate_`.
  - Source: <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/content/browser/ssl/ssl_manager.cc>
- **Android WebView `AwSSLHostStateDelegate` (keyed by host + chain SHA-256 + exact `net::Error`):**
  - `CertPolicy::Check` (`android_webview/browser/aw_ssl_host_state_delegate.cc` lines 25–33): matches `cert.CalculateChainFingerprint256()` and `allowed_iter->second == error`.
  - `AwSSLHostStateDelegate::AllowCert` / `QueryPolicy` (lines 92–98, 118–128): keyed by `cert_policy_for_host_[host]` (host only, independent of `https` vs `wss` scheme or port).
  - Source: <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/android_webview/browser/aw_ssl_host_state_delegate.cc>
- **WebSocket cert error routing through `URLLoaderNetworkServiceObserver` → `StoragePartitionImpl::OnSSLCertificateError` → `SSLManager`:**
  - `content/browser/websockets/websocket_connector_impl.cc` lines 213–228 (frame WebSockets use `CreateURLLoaderNetworkObserverForFrame(frame_id)`; Shared/Service Workers use `CreateURLLoaderNetworkObserverForServiceOrSharedWorker` with no frame).
  - `services/network/websocket.cc` lines 537–541, 1066–1076 (`OnSSLCertificateError` calls `url_loader_network_observer_->OnSSLCertificateError(...)`; `net::OK` triggers `callbacks->ContinueSSLRequest()`).
  - `content/browser/storage_partition_impl.cc` lines 2577–2602 (`StoragePartitionImpl::OnSSLCertificateError` calls `SSLManager::OnSSLCertificateError`).
  - Sources:
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/content/browser/websockets/websocket_connector_impl.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/services/network/websocket.cc>
    - <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/content/browser/storage_partition_impl.cc>
- **Worker WebSocket SSL bug reference:**
  - Source: <https://issues.chromium.org/41342138>

---

## Impact on the plan

- **§3.2 (Proxy auth `host` format & WebSocket 407):**
  - Pin the `onReceivedHttpAuthRequest` match to `host == "127.0.0.1"` (no port — Chromium passes `auth_info.challenger.host()`). Remove the `"or 127.0.0.1:<port>"` uncertainty.
  - In the M0 gate, explicitly verify that `wss://` (and `ws://`) succeeds after the main-frame load warms Chromium's `HttpAuthCache`, since WebSocket handshakes in WebView do not invoke `onReceivedHttpAuthRequest` themselves.
- **§3.5, §5, §13 (Local network permission — `targetSdk` gating & Android 16 testing):**
  - **Do NOT declare `ACCESS_LOCAL_NETWORK` in `AndroidManifest.xml` or request it at runtime while `targetSdk <= 36`**, per Google's explicit split-permission guidance. Add the manifest entry, runtime check/request, and Play Console declaration only when bumping `targetSdk` to **37 (Android 17)** (Play enforcement begins **August 25, 2027**).
  - Update §3.5 and §13 regarding `RESTRICT_LOCAL_NETWORK` on API 36: that Android 16 opt-in is now **deprecated**, requires a **device reboot** after `adb shell am compat enable`, and temporarily checked `NEARBY_WIFI_DEVICES` rather than `ACCESS_LOCAL_NETWORK`. Test the real `ACCESS_LOCAL_NETWORK` flow on an **Android 17 (API 37)** emulator/device with `targetSdk 37` instead.
- **§3.6 (Certificates & Play review):**
  - **No architecture change needed.** Confirmed that frame `wss://` reuses the main frame's `AwSSLHostStateDelegate` exception (matching our per-host cached leaf DER), and confirmed that Google Play FAQ `7071387` explicitly permits conditional `proceed()` with certificate validation. Keep the M1 Play internal-track scan and include Play review notes stating that the loopback proxy is strictly in-app/LAN-only (never a third-party proxy service) and never transmits credentials off-device.
- **§6 & §9 (`androidx.webkit` version & `minSdk 24`):**
  - Pin `androidx.webkit:webkit:1.18.0` (latest stable).
  - **No change to `minSdk 24` decision:** WebView 119 (last version for Android 7.0/7.1) supports all required features (`DOCUMENT_START_SCRIPT:1` needs ≥101; `PROXY_OVERRIDE:3` + `removeImplicitRules()` need ≥74; `CREATE_WEB_MESSAGE_CHANNEL`/`POST_WEB_MESSAGE` are built into Android 6.0/API 23 framework). Un-updated stock Android 7 devices (<74 or <101) are already handled by the runtime `WebViewFeature.isFeatureSupported` checks (§3.1, §6) and can still update up to WebView 119.
- **§7 (Opt-in BSSID binding & `ACCESS_FINE_LOCATION` on API 37+):**
  - **Flag for API 37 migration:** Effective **January 27, 2027**, Google Play requires a **Play Console declaration** for `ACCESS_FINE_LOCATION` on apps targeting **Android 17+ (API 37+)** justifying why coarse location or the Android location button is insufficient. Because BSSID binding is optional (not core functionality), evaluate when targeting API 37 whether to keep `ACCESS_FINE_LOCATION` out of the Play build or justify it carefully.
- **§11 & §14 (Android developer verification timing & console account):**
  - Clarify §11: Sept 30, 2026 pilot enforcement covers only 7 app stores in Brazil, Indonesia, Singapore, and Thailand (not Egypt, not direct sideloading); **Egypt and direct APK sideloading** fall under the **global rollout beginning January 2027** (phased over several months) on certified Android 8+ (API 26+) devices.
  - **Account strategy:** Do **not** use a Limited Distribution Account (capped at 50 invited devices) for GitHub Releases. Since the owner plans to publish on Play anyway, register via a single **Google Play Console** account ($25 once) to cover both Play and GitHub APK package/SHA-256 registration, avoiding a second $25 Android Developer Console fee. `adb install` remains exempt for all dev/smoke testing.
