# Router Page Browser — Plan v2

v2 incorporates debate round 1 with the debater (Gemini 4 Neon).

## 1. Problem

Many old ISP routers in Egypt (Huawei HG531/HG532/HG630 from TE Data / WE, Etisalat, Orange, Vodafone) can't be opened from current browsers. Users get a hard error or repeated "proceed?" warnings. People used to fall back on old Internet Explorer or UC Browser. Both are gone now, so these users have nothing.

## 2. Evidence (live probes from the dev machine, 2026-11-25)

**Huawei HG531 V1 @ 192.168.1.250** (the only real test device):
- `http://` → `307 Location: https://192.168.1.250/`.
- TLS **max 1.1**. Cipher `TLS_RSA_WITH_AES_256_CBC_SHA`. **No RFC 5746 renegotiation_info.**
- **Version intolerance:** it **hangs silently** on any ClientHello offering TLS 1.3. With `maxVersion TLSv1.2` it negotiates TLS 1.1 instantly.
- Cert CN=`mediarouter.home`, issued by Huawei's self-signed `root.home`, **expired 2026-07-09**.
- Login page: XHR challenge (`/html/ajaxref/updatachallangeajax.asp`), `SHA256(base64(SHA256(pw)) + challenge)`, `POST /index/login.cgi`, and JS-set cookies. `/js/util.js` has IE fallbacks (`document.all(id)` after `getElementById`, and `window.ActiveXObject` checked before `XMLHttpRequest`). These work in Chromium **only because** `document.all` is falsy and `ActiveXObject` is undefined. Post-login pages are not inspected yet.
- Encoding: `charset=iso-8859-1` with raw GB2312 bytes inside the JS.

**Zyxel @ 192.168.1.1** (newer, control case): HTTP OK. HTTPS is TLS 1.2 with an expired, self-signed 1024-bit cert. It loads font-awesome from a public CDN.

**Spike (Electron 45.5.0 / Chromium 156):**
- `session.setSSLConfig({minVersion:'tls1'|'tls1.1'})` is **rejected**. Chromium always offers TLS 1.3. → Native Chromium can't reach the HG531.
- Electron's in-process Node `tls` (BoringSSL) `{minVersion:'TLSv1', maxVersion:'TLSv1.2', rejectUnauthorized:false}` → TLS 1.1/AES256-SHA, `HTTP/1.1 200 OK`. **No sidecar is needed.**

## 3. Failure classes

| ID | Class |
|---|---|
| F1 | Invalid cert (self-signed, expired, mismatch, weak key, SHA-1) |
| F2 | Legacy TLS (≤1.1, RSA-kex/CBC/3DES, missing RI), **TLS 1.3 intolerance (silent hang)** |
| F3 | IE-only script/markup, UA sniffing |
| F4 | Plain HTTP + HTTPS-first browser behavior |
| F5 | HTTP Basic/Digest auth, unusual ports |
| F6 | Quirky embedded HTTP servers (malformed headers, odd encodings, framesets) |

## 4. Product (Windows 10+ x64 first; Android later in `mobile-app/`)

A single-purpose, free, open-source browser for **router/LAN admin pages only**.

- **Start screen:** enumerate physical Wi-Fi/Ethernet adapters (filtering out VPN/WARP/virtual NICs). Probe each adapter's gateway plus `.1`, `.254`, `.250` on its subnet, over http/https (8080/8443 on demand). Also show recent routers and allow manual IP/host entry.
- **Minimal chrome:** address bar, back/forward/reload/home, a "legacy connection" indicator, and a diagnostics panel (TLS rung, version, cipher, cert issues, shims applied) with **"Copy sanitized diagnostics"** (strips credentials, cookies, IPs/MACs) for GitHub issues.
- **Friendly ar/en error screens:** offline/unplugged, APIPA `169.254.x.x`, wrong subnet, router unreachable, ActiveX/Flash unsupported notice.
- **UI:** Arabic (RTL) + English.
- **Persistence:** router cookies/auth live in an **in-memory** session partition only. Bookmarks, recent addresses and per-host compat settings go in a JSON config.

## 5. Architecture

Electron 45 + TypeScript. Two `WebContentsView`s with **two sessions**:
- **`ui` session:** toolbar/start screen. Default strict networking, no proxy, `contextIsolation`, `sandbox`.
- **`router` session:** in-memory partition. Routed through the in-app proxy. Hardened as described in 5.4.

### 5.1 Transport: in-app proxy (decided; native Chromium and `protocol.handle` rejected)

An in-process Node proxy listens on `127.0.0.1:<ephemeral port>` and requires a **per-launch random `Proxy-Authorization`** credential. The `router` session is pointed at it with `setProxy({mode:'fixed_servers', proxyRules:'127.0.0.1:<port>'})`. The credential is supplied in `app.on('login')` when `authInfo.isProxy` is true.

On every request the proxy does **scope resolution once**: it resolves the hostname (A + AAAA), normalizes IPv4-mapped IPv6, and classifies the target:
- **Private** (RFC1918, 100.64/10, IPv6 ULA fc00::/7; loopback **only** with `ROUTERPAGE_TEST_MODE=1`). It dials the **validated IP directly**.
- **Public**. See below.

There are three request types:
- **`CONNECT` to a private target → TLS-to-TLS MITM.** The proxy terminates the client side with a leaf cert for the host (SAN = IP or DNS, always) signed by the ephemeral CA (5.2). It dials upstream with the **TLS ladder** and then pipes raw bytes both ways. It never parses HTTP inside the tunnel, so cookies, 401 auth, redirects, WebSockets, uploads and quirky servers all stay native to Chromium.
- **Absolute-form HTTP to a private target (plain `http://`) → forward proxy.** Use `http.request` upstream with `insecureHTTPParser: true`. Preserve `rawHeaders` and binary bodies, and stream both directions. Do not follow redirects.
- **Public targets → plain TCP tunnel or block, depending on policy (5.4).** Public targets never get MITM and never get relaxed TLS.

**TLS ladder** (per `(ip, port)`; the winner is cached in memory and the cache entry is dropped on failure). Each rung has a **3 s handshake timeout**:
1. `{minVersion:'TLSv1', maxVersion:'TLSv1.2'}`
2. `{minVersion:'TLSv1', maxVersion:'TLSv1'}`
3. TLS 1.0 only, minimal ciphers `AES256-SHA:AES128-SHA:DES-CBC3-SHA`, no SNI
4. `{minVersion:'TLSv1.2', maxVersion:'TLSv1.3'}`, used only if rung 1 got an explicit `protocol_version` alert

Never send an IP literal as SNI. Upstream uses `rejectUnauthorized:false`, and the upstream cert's problems are recorded for diagnostics.

**Future escape hatch** for routers that need SSLv3 or small DHE: swap the upstream dialer for a static OpenSSL-backed binary behind the same proxy. Go `crypto/tls` can't do SSLv3 or FFDHE, so it isn't an option. Not in v1.

### 5.2 Certificates
- A **fresh in-memory CA on every launch** (short validity, never written to disk, never added to the OS store). Leaf certs are minted on demand and cached in memory. Use a small, well-maintained X.509 lib (`@peculiar/x509` or `node-forge`, chosen in M0).
- `router` session `setCertificateVerifyProc`: **private hosts** must chain to this launch's CA, otherwise reject (`-2`). **Public hosts** get Chromium's normal verification result (`-3`).

### 5.3 IE compatibility (data-driven, after inspecting the real pages)
- Register shims with `session.registerPreloadScript` (frame type covering subframes) so `<frameset>`/`<iframe>` pages get them.
- **Additive only, and only when absent:** `attachEvent`/`detachEvent`, `createPopup`, and a `showModalDialog` best effort (child window; documented limitation: `dialogArguments` is limited to cloneable data).
- **Never** make `document.all` truthy and **never** define `ActiveXObject` globally, because the HG531 relies on both being absent.
- An IE User-Agent and aggressive quirks stay behind a **per-host toggle**, off by default.
- The final shim list is driven by what the post-login inspection in M0 actually finds.

### 5.4 Security policy (router session)
- **Top-level navigation, redirects and popups** are allowed only to private targets (`will-navigate`, `will-redirect`, `setWindowOpenHandler`, checked identically on popups). A clicked public link opens in the system browser after a confirmation.
- **Public sub-resources:** see the open point in §11 (debate round 2).
- **Redirects from anywhere into a private target are blocked** unless the initiator is itself private.
- Deny all permission requests (camera, mic, geo, notifications, USB, HID, serial, etc.).
- `contextIsolation`, `sandbox`, `nodeIntegration:false`, no `<webview>`, no `BrowserView`.
- Loopback is never in scope in production. The proxy rejects unauthenticated clients and non-scope targets.

### 5.5 Other
- `window.open` opens in-app child windows in the same `router` session with the same policy.
- Downloads and uploads are allowed (config backup/restore, firmware).
- `explicitly-allowed-ports` only for specific blocked ports a real router needs. None in v1.
- No telemetry.

## 6. Repo layout
```
browser/
  src/main/      app, windows/views, proxy/, tls-ladder, ca, scope-policy, security
  src/preload/   ie-compat shims, ui bridge
  src/renderer/  toolbar + start screen + error screens (ar/en)
  test/mock-router/   fixtures (system Node/OpenSSL)
  test/unit/  test/e2e/   (Vitest + Playwright _electron)
mobile-app/      (later)
docs/
```

## 7. Testing
- **Mock router suite** (it stands in for every router we don't own):
  - TLS 1.0-only + AES256-SHA + expired self-signed cert
  - **TLS 1.3 blackhole:** a TCP front that peeks the ClientHello and stays silent if `supported_versions` includes 0x0304, otherwise forwards to the TLS 1.0 server
  - HTTP→HTTPS 307
  - Huawei-like login (challenge + SHA256 + JS cookies + Set-Cookie)
  - `<frameset>` pages
  - Basic + Digest auth
  - Malformed headers / non-UTF8 bodies
  - Multi-MB upload
  - A WebSocket
- **Security regression tests:** public→private redirect blocked, loopback blocked in production mode, unauthenticated proxy client rejected, DNS name resolving to a public IP is not MITM'd, mixed public/private DNS answers handled, popups follow the same policy.
- **CI guard:** Electron's own `tls.connect` against the TLS 1.0 mock. This catches any Electron/BoringSSL upgrade that drops TLS 1.0.
- **Unit tests:** scope classifier (IPv4/IPv6/mapped/edge ranges), ladder logic (with fake timers), cert-verify decision, shims.
- **E2E:** Playwright `_electron` against the mock (test mode).
- **Real device:** an automated HG531 smoke test (login page renders, challenge XHR returns 200). Full login and saving settings are checked manually by the user. Missing-RI is covered only by the real HG531.

## 8. Packaging & distribution
- Free and open source.
- **Primary:** a zipped portable folder (instant launch, `userData` redirected next to the exe).
- **Secondary:** an electron-builder `portable` single exe, tested against Defender/SmartScreen in **M1**.
- NSIS installer optional.
- Windows 10+ x64 requirement stated clearly.
- Unsigned at first, with an Arabic SmartScreen walkthrough. Apply for free OSS signing (SignPath Foundation).

## 9. Milestones
- **M0 (spike, short):** minimal proxy (CONNECT MITM + ladder rung 1) + ephemeral CA in a bare Electron window → log into the HG531 (user supplies credentials at runtime; nothing stored) → capture 3–4 post-login pages (WLAN/WAN/System) and **save one harmless setting**. Record the findings in `docs/hg531-findings.md`. Choose the X.509 lib.
- **M1:** production proxy (both request types, full ladder, scope resolution, proxy auth), cert policy, two-session shell + security policy, mock router suite + security tests + CI guard. Also test the portable exe against Defender.
- **M2:** start screen (NIC-aware detection, probing, recents), diagnostics panel + copy report, ar/en UI + error screens.
- **M3:** IE compat layer (driven by the M0 findings), auth dialog, popups/downloads/uploads polish.
- **M4:** packaging (zip + portable exe), README (ar/en), release.

## 10. Rejected alternatives (and why)
- **Native Chromium TLS:** Electron 45 rejects tls1/1.1, and Chromium always offers TLS 1.3, which the HG531 hangs on.
- **`protocol.handle('https')`:** no native Set-Cookie/Cookie handling, breaks the 401 `login` flow, no WebSockets, fragile POST/redirect handling, and no Android equivalent (`shouldInterceptRequest` doesn't expose POST bodies).
- **Plain HTTP reverse proxy on 127.0.0.1:** breaks origin, absolute `Location`s, cookie attributes and hard-coded URLs.
- **CEF / old Chromium / WebView2:** unpatched engines, a big maintenance burden, or no per-session cert control.
- **PAC routing:** `dnsResolve` TOCTOU (rebinding). Replaced by fixed proxy + resolve-once in the proxy.
- **Persisted CA key:** risk with no benefit.

## 11. Decisions from debate round 2 (binding)
1. **Public sub-resources:** allow only `GET` of `stylesheet` / `font` / `image` to public hosts, through a **non-MITM plain tunnel with strict Chromium verification**.
   - Public **`script` is blocked by default**, with a per-host opt-in toggle. Reason: an expired CDN domain could be re-registered by anyone, and a script from it would run inside the router's origin.
   - Block public subframes and any non-GET.
   - Block **all 3xx redirects** on public sub-resources.
   - Strip `Referer`/`Origin` on requests to public hosts.
   - Public tunnel dial timeout is **3 s** (offline setups must not stall).
2. **Plain `http://` private targets go through the forward proxy**, with these mandatory guards:
   - **(a)** Strip `Proxy-Authorization`, `Proxy-Connection` and all hop-by-hop request headers before forwarding. Otherwise the proxy secret leaks onto the LAN.
   - **(b)** Upstream `http.Agent({keepAlive:false})`.
   - **(c)** Strip hop-by-hop **response** headers (`Transfer-Encoding`, `Connection`, `Keep-Alive`, ...) and preserve multi-value headers (`Set-Cookie`, `WWW-Authenticate`) as arrays.
   - **(d)** On `CONNECT`, **peek the first client byte**: `0x16` → TLS MITM, anything else (e.g. `ws://`) → raw TCP pipe to the validated IP.
3. **TLS ladder rung 3** is attempted for IP literals too. Its compact cipher list shrinks the ClientHello.
4. **`setProxy` must include `proxyBypassRules: '<-loopback>'`.** Chromium otherwise bypasses the proxy for loopback implicitly. With this rule, loopback is forced into the proxy, which rejects it in production and routes it to the mock in test mode.
5. **Cert verification is bound to the proxy's state, not hostname guessing.**
   - The proxy keeps an in-memory map of minted `(hostname → leaf fingerprint)` and of hosts it opened public tunnels for.
   - `setCertificateVerifyProc`: the cert matches a proxy-minted leaf from this launch's CA → `0`. The host was public-tunnelled → `-3`. Otherwise → `-2`.
   - `app.on('login')` supplies the proxy secret only if `authInfo.isProxy && host === '127.0.0.1' && port === proxyPort`.
6. **Portable `userData`:** next to the exe if that folder is writable, otherwise fall back to `%APPDATA%`.
