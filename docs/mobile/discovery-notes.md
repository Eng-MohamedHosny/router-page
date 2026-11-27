# M2: Router discovery (2026-11-27)

Everything lives in `mobile-app/app/src/main/java/io/github/engmohamedhosny/routerpage/discovery/`
with JVM unit tests in `mobile-app/app/src/test/java/io/github/engmohamedhosny/routerpage/discovery/`.
**JVM-tested only** (plus a read-only hand-run JVM probe against the two real routers): nothing is
wired into `App.kt`, `MainActivity`, or the UI screens yet, and no Gradle or non-`discovery/` files
were modified.

## Files
| File | What |
|---|---|
| `DiscoveryModels.kt` | `SubnetInfo`, `LanSummary`, `NetworkState` (`NoLan`, `MobileDataOnly`, `Apipa`, `Ready`), `RouterScheme`, `CertSummary`, `TlsSummary`, `DiscoveryResult`, `DiscoveryEvent`, `ProbePort`, `ProbeOptions`, `UnreachableReason`, `ConnectionCheckResult` |
| `Gateways.kt` | Reads `LanNetworks.current()` + `vpnActive` (+ optional `mobileDataActive` probe), classifies `NetworkState`, computes subnets and private-only de-duplicated probe candidates (including `/16`, `/25`, `/30`, `/31`, `/32` edge prefixes) |
| `CertParser.kt` | Unverified leaf X.509 DER → `CertSummary` (subject, issuer, validity window, SHA-256, expired/not-yet-valid/self-signed) via JCA with Bouncy Castle ASN.1 fallback |
| `PageParser.kt` | Byte-safe HTTP head/body parser (ISO-8859-1 headers, lenient chunked decoding, byte-level `<title>` extraction resilient to ISO-8859-1 + raw GB2312 bytes as on the HG531) and router model/vendor guesser |
| `Prober.kt` | Bounded concurrent probing (`Semaphore(8)`), streaming `Flow<DiscoveryResult>` / `Flow<DiscoveryEvent>`, instant socket-closing cancellation, single rung-1 legacy TLS handshake + single read-only `GET /` (≤ 16 KB, no POST, no credentials, no retries), and `checkConnection` for a saved router address |

## Wiring (for M2 UI integration)
```kotlin
val gateways = Gateways(
    networks = networkTracker,
    mobileDataActive = Gateways.mobileDataProbe(applicationContext),
)
val prober = Prober(dialer = lanDialer) // LanDialer is both Dialer and HostResolver

// Start screen scan (collect in a viewModelScope / rememberCoroutineScope; cancel on leave):
prober.discover(gateways, ProbeOptions(includeAlternatePorts = false)).collect { event ->
    when (event) {
        is DiscoveryEvent.State -> showNetworkState(event.networkState)
        is DiscoveryEvent.Found -> addDiscoveredRouter(event.result)
        is DiscoveryEvent.VpnLockdown -> showVpnLockdownBanner()
    }
}

// Router menu "Check connection":
when (val check = prober.checkConnection(savedRouter.address)) {
    is ConnectionCheckResult.Answered -> showStatus(check.summary) // "answered in N ms"
    is ConnectionCheckResult.NotAnswering -> showOffline(check.reason)
}
```

## Behaviour notes
- **Candidate generation:** per tracked network, private gateways first (IPv4 before IPv6), then
  `.1`, `.254`, `.250` of its `/24`, de-duplicated across interfaces and excluding all of the
  device's own addresses and all non-private addresses (`Scope.classify == AddressClass.PRIVATE`).
  - Narrower prefixes (`/25`–`/30`): strictly bounded to usable host addresses inside the prefix
    (never outside the subnet, never network or broadcast addresses; includes first/last usable host
    such as `.5` on `192.168.1.4/30`). `/31` yields the single RFC 3021 peer; `/32` yields gateway only.
  - Wider prefixes (`< /24`, e.g. `/16`): never enumerates the whole subnet — probes the gateway's
    `/24` (if in-prefix), own `/24`, and subnet base `.1`.
- **Network states:** `NetworkState` carries `vpnPresent: Boolean` on every variant (`NoLan`,
  `MobileDataOnly`, `Apipa`, `Ready`) so a split-tunnel VPN does not block LAN discovery while an
  Always-On VPN lockdown is surfaced immediately as `DiscoveryEvent.VpnLockdown` (or
  `UnreachableReason.VPN_LOCKDOWN` in `checkConnection`) when `LanDialer` hits a refused bind.
- **Ports & concurrency:** `:443` and `:80` are probed concurrently with 1.5 s connect / 1.5 s read
  timeouts; `:8443` and `:8080` are probed only when `ProbeOptions.includeAlternatePorts = true`.
  A shared `Semaphore(8)` bounds live sockets across the entire scan.
- **HTTPS & HTTP probes:** HTTPS does one `Rung.ONE` handshake via `LegacyTlsClient` (no IP SNI,
  no RFC 5746 requirement) to capture version, cipher, and leaf cert summary, followed by a
  best-effort `GET /` (≤ 16 KB) on that same TLS session (needed because routers like the HG531
  answer `307` with an empty body on `:80`). HTTP does one `GET /` (≤ 16 KB), stopping early on
  `</title>` or `Content-Length` completion (avoids stalling on routers that ignore `Connection: close`).
- **Check connection:** probes TCP reachability via `LanDialer` (resolving hostnames through
  `LanDialer` / `Scope`, never the system default network) with a 150 ms grace window after the first
  open port so a silently dropped sibling port does not stall the check.

## Needs from `net/` and `proxy/`
- **`net/` (`LanNetworks` / `NetworkTracker`) — optional enhancements (not blocking):**
  1. `LanNetworks` does not currently track cellular/mobile data (`TRANSPORT_CELLULAR`). Today
     `Gateways` accepts `mobileDataActive: () -> Boolean` and ships `Gateways.mobileDataProbe(context)`
     using `ConnectivityManager.activeNetwork` (`ACCESS_NETWORK_STATE` only). Adding
     `val cellularActive: Boolean` to `LanNetworks` / `NetworkTracker` would make `LanNetworks` the
     single source of truth for all network states.
  2. `LanNetwork.gateways` currently flattens all `LinkProperties.routes` gateways without marking
     which ones belong to `isDefaultRoute`. Sorting default-route gateways first (or exposing
     `defaultGateways`) in `NetworkTracker.AndroidLanNetwork` would preserve priority on multi-route
     Ethernet interfaces.
- **`proxy/`:** no changes needed; all required types (`Dialer`, `DialException`, `HostResolver`,
  `ProxyError`, `Scope`, `Authority`, `Rung.ONE`, `LegacyTlsClient`, `cipherSuiteName`, `TlsCryptos`,
  `closeQuietly`) are already public and used read-only.

## Real routers (hand-run read-only JVM check, not in the test suite)
Read-only `Prober.probe` (single rung-1 TLS handshake + single `GET /`, ≤ 16 KB) and
`Prober.checkConnection` run once by hand from a scratch JVM runner against the two local routers on
2026-11-27 (no logins, no POSTs):

| Router | Crypto | Open ports | Preferred | TLS | Cert summary | Title / Model guess | `checkConnection` |
|---|---|---|---|---|---|---|---|
| HG531 (`192.168.1.250`) | `TlsCryptos.upstream` | `[443, 80]` | `HTTPS:443` | `TLS 1.1`, `TLS_RSA_WITH_AES_256_CBC_SHA`, `rfc5746=false` | `CN=mediarouter.home,…`, issuer `CN=root.home,…`, expired (`2026-07-09`), not self-signed | `Login` / `Huawei router` | `answered in 8 ms` |
| ZyXEL (`192.168.1.1`) | `TlsCryptos.upstream` (desktop JDK) | `[443, 80]` | `HTTP:80` (fallback) | *(none on desktop JDK — lacks RSA-PSS `SHA256WITHRSAANDMGF1`, same as `m1a-notes.md`)* | — | `Welcome to the Web-Based Configurator` / `Zyxel router` | `answered in 13 ms` |
| ZyXEL (`192.168.1.1`) | `BcTlsCrypto` | `[443, 80]` | `HTTPS:443` | `TLS 1.2`, `TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256`, `rfc5746=true` | `O=Internet Widgits Pty Ltd,…`, expired (`2025-01-01`), self-signed | `Welcome to the Web-Based Configurator` / `Zyxel router` | `answered in 10 ms` |

## Verification
- Full JVM unit test run (`./gradlew -Dorg.gradle.jvmargs=-Xmx1g testDebugUnitTest`): **260 tests across 31 suites, 0 failed, 0 skipped** — including **35 new discovery tests** (`GatewaysTest`: 13, `PageParserAndCertTest`: 10, `ProberTest`: 12).
