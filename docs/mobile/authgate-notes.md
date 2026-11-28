# HTTP Auth Cache Gate — Proxy Notes (Plan §18)

Implements the proxy side of the HTTP auth cache gate (plan §18). The call sites are wired in the session core (`session/HttpAuthGate.kt`, `session/RouterSession.kt`); see `m2wire-notes.md`, "Consolidation".

## Public API on `ProxyServer`

All methods are thread-safe and canonicalise `host` via `canonicalAuthHost` (trimmed, lower-case, `:port` stripped, IPv6 `[...]` brackets and trailing `.` removed):

- `noteAuthChallenge(host: String)` — adds canonical host to `hostsWithAuthCache`; emits coarse log `auth.gate.on <host>` on first registration.
- `armAuth(host: String)` — adds canonical host to `authArmed` so Basic/Digest credentials pass through.
- `disarmAuth(host: String)` — removes canonical host from `authArmed` (re-enabling gating if it is in `hostsWithAuthCache`).
- `closeTunnels(host: String)` — closes every active and idle connection to canonical `host` across all ports (MITM TLS, raw CONNECT, and in-flight plain-HTTP forward), tearing down both client and upstream sockets together (coupled close).
- `isAuthGated(host: String): Boolean` — true iff canonical `host` is in `hostsWithAuthCache` and not in `authArmed`.

## Behaviour

### Plain HTTP (`ForwardHandler`)
- Matches canonical host against the absolute-form target and the request `Host` header.
- When gated, strips `Authorization` headers whose leading auth-scheme token is `Basic` or `Digest` (case-insensitive, whitespace-tolerant), while keeping all other schemes (`Bearer`, `NTLM`, `Negotiate`, custom) and preserving non-gated headers when multiple `Authorization` headers are present. Logs only `auth.strip <host>`.
- On any upstream `401` carrying a `WWW-Authenticate` challenge for `Basic` or `Digest` (RFC 9110 §11.6.1 multi-header / comma-separated / quoted-param aware), self-registers `noteAuthChallenge(authority.host)`.

### HTTPS / MITM (`ConnectHandler` + `GatedMitmRelay`)
- **Not gated at tunnel start (never challenged or armed):** takes the exact existing raw `Pipe` fast path with zero parsing or header modification.
- **Gated at tunnel start:** runs both decrypted legs through `GatedMitmRelay` (built on `HttpHead` + `HttpFraming`, preserving plan §16.1's one-reader / one-writer per TLS protocol invariant):
  - Parses **every** request on the connection (keep-alive and pipelining safe), stripping Basic/Digest `Authorization` headers whenever gated (matching CONNECT authority, `Host` header, or absolute-form target).
  - Strips existing `Connection` / `Keep-Alive` / `Proxy-Connection` headers and injects `Connection: close` on requests (except requests carrying `Upgrade`, which keep non-keep-alive/non-close `Connection` tokens such as `Upgrade`) and on final non-1xx responses (interim `100`–`199` responses pass through without `Connection: close`).
  - A `101 Switching Protocols` response to an `Upgrade` request hands both legs off to a raw byte pump (from the existing `BufferedInputStream`s so no buffered frame bytes are lost) using `upgradedIdleMillis`.
  - If the host becomes armed mid-connection (`armAuth(host)`), the current connection still injects `Connection: close` and closes immediately after finishing its response so the next request opens a fresh fast-path tunnel.
- Never logs credentials, realms, nonces, or header values — only `auth.gate.on` and `auth.strip`.

## JVM Mocks Added (`SignInMocks`, `SignInMockRouter.kt`)

Existing ports (`18600`–`18605`, `18609`) are unchanged:

| Mock | Kind | Default Port | Behaviour |
|---|---|---|---|
| `digest` | `MockKind.DIGEST` | `18606` | `http` → `307` → `https`; RFC 2617/7616 MD5 `Digest` (`qop="auth"`) 401 on `/` |
| `digestPlain` | `MockKind.DIGEST_PLAIN` | `18607` | Plain `http` only; RFC 2617/7616 MD5 `Digest` (`qop="auth"`) 401 on `/` |
| `basicKeepAlive` | `MockKind.BASIC_KEEP_ALIVE` | `18608` | `http` → `307` → `https`; `GET /` is public 200 OK with `Connection: Keep-Alive` (ignores `Connection: close`); `GET /admin` requires `Basic` 401 |
| `basicAltPort` | `MockKind.BASIC` | `18610` | Non-standard-port `Basic` HTTPS router (distinct port from `basic` on `18603`) |

All four are registered on the control port (`18609`) for `/stats` and `/rotate?<name>`.

## Wiring (done)
1. In `onReceivedHttpAuthRequest(host, realm)` (for router hosts, not proxy 407): call `proxy.noteAuthChallenge(host)` before answering.
2. On every answer path (auto sign-in, manual dialog, "allow and update"): call `proxy.armAuth(host)` **before** `handler.proceed(user, pass)`.
3. On tab close, Forget, router switch, wrong-password outcome, or session wipe: call `proxy.disarmAuth(host)` and `proxy.closeTunnels(host)`.

## Router-switch wipe fix (§5 / §18)
- Previously, switching routers inside a tab while other tabs were open wiped only the **new** host (`WipeScope.Host` on `next`), leaving the **previous** router's cookies and WebStorage behind.
- `SessionIsolation.kt` now exposes `wipeForOpen(next, previous, others)` (`OpenWipePlan.Everything` / `OpenWipePlan.Hosts`), and `RouterSessions.kt` tracks `lastOpened` per `RouterSession`:
  - When no other tab is open, runs the full wipe (`Wipes.everything`).
  - When other tabs are open, wipes the previous host (unless still open in another tab) **and** the new host (unless the same saved router is shared with another tab), deduplicating same-host switches and calling `httpAuth.disarm(host)` (`disarmAuth` + `closeTunnels`), cookie expiry, and `WebStorage.deleteOrigin` (including non-default ports).
- Covered by `session/SessionIsolationTest.kt` (8 JVM tests).

## Instrumented Verification (`rp-api24`, `-writable-system`, WebView 113, `directDial=true`)
- `AuthGateFlowTest`: **8 / 8 PASS** (217.4 s) — Basic/Digest over https & plain http, wrong-password one-attempt + manual recovery, keep-alive `GET /` then `/admin` (`18608`), alternate port (`18610`), and explicit `http://` → `307` → `https://` redirect landing on a 401 (`18603`).
- `SignInFlowTest`: **11 / 11 PASS** (156.1 s).
