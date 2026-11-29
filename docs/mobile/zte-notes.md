# ZTE ZXHN H168N short HTTP body fix (Task A)

Field report (`docs/reports/2026-11-28-zte-h168n-short-body.md`): the ZTE ZXHN H168N declares a
`Content-Length` larger than the plain-HTTP body it sends, then closes the socket. Forwarding that
length verbatim made Android WebView fail with `ERR_CONTENT_LENGTH_MISMATCH`.

## What changed
- **Plain-HTTP re-framing (`ForwardHandler`, `HttpFraming`, `ProxyServer`)**:
  - Responses with `Content-Disposition: attachment` (exact disposition-type token match) keep
    `Content-Length` and strict `copyExactly`; any truncation or I/O error resets the client socket
    with `SO_LINGER(true, 0)` and skips `closeGracefully`.
  - Other `BodyFraming.Length` bodies with length `> 0` drop `Content-Length` and stream as
    `Transfer-Encoding: chunked` via `HttpFraming.copyUpTo`.
  - Clean EOF before the declared length writes `0\r\n\r\n`, finishes normally, and calls
    `ProxyListener.onShortBody(host, port, expected, got)`. Bytes past the declared length are dropped.
  - Any mid-body `IOException` writes no terminator and aborts the client socket with TCP RST.
  - A `200` declaring `Content-Length > 0` with `0` bytes is rejected via a first-chunk pre-read
    before headers are written and returns the proxy's `bad-response` error page.
  - `HEAD`, `1xx`, `204`, `304`, `Content-Length: 0`, and router-chunked responses keep prior rules.
- **Diagnostics and redaction (`ProxyEvents`, `UpstreamTlsRecords`, `RouterError`, `RouterClient`, `Presentation`, `RpLog`)**:
  - `UpstreamTlsRecords` stores the latest `ShortBodyInfo(expected, got)` per normalized `(host, port)`.
  - `RouterError` carries sanitized `netError: String?` from `WebResourceError.description` and maps
    broken-response Chromium error names (not numeric codes) to `bad-response`.
  - `DiagnosticsInfo` / `sanitizedDiagnostics` include `Short body: expected X, got Y` and
    `Error: <code> (net::ERR_...)` without host, IP, path, or body content.
  - `RpLog.redactForRelease` maps short-body forward logs to coarse code `proxy.forward.short_body`.
- **Not changed here**: HTTPS MITM/tunnel paths stay strict; UI composables and screens are untouched.

## Part B: One-time automatic HTTPS fallback
- When a main-frame `GET` to `http://` (no explicit port or port 80) fails with `bad-response`
  (proxy header/lookup or Chromium broken-response net errors such as `ERR_CONTENT_LENGTH_MISMATCH`),
  `RouterSession` defers showing the error (`pageError` stays `null`, error-page `onFinished`/reveal
  suppressed) and actively probes `host:443` with `TlsLadder` on `Dispatchers.IO` (≤ 3 s, socket
  closed afterwards, never relying on cached results).
- If TLS negotiates, it loads `https://host/path?query` once (calling `crashRecovery.onLoadRequested`
  and keeping sign-in armed); otherwise it shows the original error.
- Bounded to one attempt per open (`open()`/`close()` reset; `reload()`/`loadAgain()`/`suspendPage()`
  cancel any in-flight probe). Logs coarse events `load.https_fallback.tried/ok/skipped` with no host/IP.
