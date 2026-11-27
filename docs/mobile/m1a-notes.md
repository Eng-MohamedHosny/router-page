# M1-A: the proxy core (2026-11-27)

What M1-A added to `mobile-app/`: `proxy/**`, the new `net/**` package, and their JVM tests and
mocks. **Nothing is wired into the app yet** (see Wiring), and nothing here has run on a device or
an emulator: it is JVM-tested only.

## Error codes
When the proxy refuses or fails a request it answers with a `text/plain` one-liner and the header
`X-RouterPage-Error: <code>`. The codes are `proxy.ProxyError`.

| Code | Meaning | Status |
|---|---|---|
| `out-of-scope` | Not a private LAN address (public, link-local, loopback, bad host) | 403 |
| `dns` | The name did not resolve | 502 |
| `unreachable` | No TCP connection (refused, no route, connect timeout), or it was lost before a response | 502 |
| `timeout` | Connected, but the router never answered (a forwarded request, or silence on every TLS rung) | 504 |
| `tls-handshake` | The router answered, but no TLS rung succeeded | 502 |
| `vpn-lockdown` | Binding to the LAN was refused while a VPN is up | 502 |
| `no-lan-network` | No Wi-Fi/Ethernet network reaches the target | 502 |
| `pin-mismatch` | An armed sign-in pin refused the upstream (wrong certificate, or plaintext) | 502 |
| `bad-response` | The router's response cannot be parsed or delimited safely | 502 |

Inside an open tunnel the status is always **502**, whatever the table says.

### What the WebView can see
| Case | Where the code is | What the WebView gets |
|---|---|---|
| Forwarded `http://` request | response header | `onReceivedHttpError` with the header; the body renders |
| `https://` / `wss://`: router fails **after** the downstream handshake | 502 inside the TLS tunnel | the same |
| `ws://`: router cannot be dialled | 502 inside the raw tunnel | a failed WebSocket |
| `CONNECT` refused before the tunnel (`out-of-scope`, `dns`, `no-lan-network` or `vpn-lockdown` found while resolving) | response to `CONNECT` | **only a tunnel error**: Chromium hides `CONNECT` responses, header included |

So the UI must not rely on the header alone. `ProxyServer.lastFailure(host, port)` returns the code
for every row above, and is cleared by the next success for that `host:port`.

A router cannot forge the header on the forward path (it is stripped). Inside a TLS tunnel the proxy
passes bytes through, so there `lastFailure` is the authority.

## HTTP forwarding rules
Tested one by one in `ForwardFramingTest`.

- Heads are bytes read and written as ISO-8859-1. Junk lines, nameless headers, bare LF, folded
  lines, a missing reason phrase and extra spaces are tolerated; a bare CR or NUL becomes a space.
- Hop-by-hop headers and everything named in `Connection:` are stripped both ways. One request per
  connection on both sides.
- Request bodies: `Content-Length`, or chunked passed through. Conflicting or unreadable lengths get
  a 400 before the router is dialled. The proxy answers `Expect: 100-continue` itself.
- Responses: HEAD/1xx/204/304 have no body; then `Transfer-Encoding` (chunked passed through with
  extensions and trailers; line endings become CRLF; `identity` ignored); then `Content-Length`;
  then until close.
- Redirects are never followed. A 407 from a router, an unasked 101, a bad status line or a bad
  `Content-Length` are `bad-response`.
- The request target is split by hand: `java.net.URI` rejected `|`, `{`, `}` and `_` hosts, which
  Chromium sends as they are (M0 answered 400).

## Timeouts (`ProxyTimeouts`)
| | |
|---|---|
| TCP connect | 5 s |
| Each wait for the router on a forwarded request | 60 s (was 30 s) |
| A forwarded request with no progress at all, blocked writes included | 90 s |
| TLS ladder rung | 3 s of silence (unchanged) |
| Raw tunnel, or a TLS tunnel whose router answered `101`, idle both ways | **120 s** |
| Other TLS tunnels, idle both ways | 5 min (unchanged) |

## Network binding (`net/`)
- `NetworkTracker` registers two callbacks: Wi-Fi **or** Ethernet without the INTERNET/VALIDATED
  requirements (`NOT_VPN` stays), and VPNs. It needs `ACCESS_NETWORK_STATE` only.
  `ACCESS_LOCAL_NETWORK` is not declared (targetSdk 36, plan §17).
- `selectNetwork`: longest own prefix containing the target; else a default route of the target's
  family; else `no-lan-network`.
- `LanDialer` binds every upstream socket and resolves names with `network.getAllByName`, default
  route networks first. IP literals are never looked up. Loopback (test builds only) is unbound.
- `vpn-lockdown`: a bind that throws (or an `EPERM` from connect) while a VPN network exists.
- The first request after start waits up to 1.5 s for the first callback.
- `LanNetwork.addresses` and `.gateways` are there for M2 discovery (gateways, APIPA).

Limits:
- Lockdown with the always-on VPN **disconnected** shows no VPN network, so it reads as
  `unreachable`.
- The `NetworkCallback` code itself has no JVM test; `LanStore`, the selector and the dialer do.
- An API 24 emulator has, as far as I know, no virtual Wi-Fi (not verified). There every dial would
  be `no-lan-network`: use `DirectDialer` in a debug build for emulator gates if so.

## Sign-in pin
`proxy.signInPin.arm(ip, port, certSha256)` / `disarm(ip, port)` / `disarmAll()`.

- `ip` is the dialled address, an IP literal. For a router opened by name, take it (and the SHA-256)
  from `ProxyListener.onUpstreamTls`.
- While armed: another certificate, a plaintext forward or a raw tunnel to that `(ip, port)` is
  `pin-mismatch`, and nothing is sent to the router.
- Arming also closes already-open connections to that `(ip, port)` that do not match, because
  Chromium would reuse them.
- The pin is per port: an `https` pin on 443 says nothing about port 80.

## Wiring (not done: `App.kt` and `web/**` belong to M1-B)
```kotlin
val networks = NetworkTracker(applicationContext, RpLog::i).also { it.start() }
val dialer = LanDialer(networks)
val scope = Scope(dialer)                       // resolves through the bound network
val proxy = ProxyServer(
    credentials, scope, ca, RpLog::i,
    onAuthenticated = { authGate.onAuthenticated() },
    dialer = dialer,
    listener = listener,                        // optional: onUpstreamTls, onFailure
)
// for the UI:
proxy.lastFailure(host, port)?.error            // in onReceivedError / onReceivedHttpError
proxy.signInPin                                 // M3
```
Until `dialer` and `Scope(dialer)` are passed, the app behaves as in M0: unbound sockets and the
system resolver. `ProxyListener` is called on proxy threads and must not throw.

## Real routers, from the dev PC (read-only GETs of `/`)
| Router | Result |
|---|---|
| HG531 `http://192.168.1.250/` | forwarded: 307 to https |
| HG531 `https://192.168.1.250/` | rung 1, TLS 1.1, AES256-SHA, no RFC 5746; 200, 11883 bytes through the MITM. It says `Connection: Keep-Alive` even when asked to close |
| ZyXEL `http://192.168.1.1/` | forwarded: 200, `Content-Length` 1485 |
| ZyXEL `https://192.168.1.1/` | **fails on the desktop JDK only**: it has no `SHA256WITHRSAANDMGF1` (RSA-PSS) signature, so `bctls` raises `internal_error`. The same happens with M0's client over a plain socket; M0 reached this router on Android 7 and 16 |

The last row matters for a JVM `tools/router-smoke`: it would need a provider with that algorithm
(or `BcTlsCrypto`).
