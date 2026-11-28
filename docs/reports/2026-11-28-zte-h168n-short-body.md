# Report for the mobile thread: ZTE ZXHN H168N, short HTTP body (-354)

From: desktop orchestrator, 2026-11-28. Status on desktop: **fixed and confirmed on the real router by a tester** (page opens, auto sign-in works).

## Symptom
- Router: ZTE ZXHN H168N, at `http://192.168.1.1`. Port 443 is also open, with TLS 1.0 only.
- Desktop before the fix:
  - The page never opened, and the app showed "Can't reach 192.168.1.1" (power / same network / scan steps), even though the router was on the same subnet.
  - Diagnostics: `connection: http-forward`, `error: net error -354`.
- `-354` is Chromium's `ERR_CONTENT_LENGTH_MISMATCH`. The router declares a `Content-Length` and then sends fewer bytes and closes the connection. Embedded ZTE web servers do this. Desktop browsers tolerate it, but our proxy did not.

## Root cause on desktop
- The plain-HTTP forward copied the router's `Content-Length` to Chromium.
- When the body ended early, the proxy destroyed the response, and Chromium raised -354 on the main frame.
- The error mapper also treated every main-frame failure as "unreachable", which is wrong here: the router had answered.

## Same bug on Android (please verify and fix)
`mobile-app/.../proxy/ForwardHandler.kt` and `HttpFraming.kt` have the same pattern:
- For `BodyFraming.Length`, the router's length is sent to the WebView as `Content-Length`.
- `HttpFraming.copyExactly` then throws `FramingException("truncated body …")` when the router closes early.
- The WebView therefore receives a declared length with a short body, which is the same failure as desktop. The page will not load on an H168N, or loads blank or with an error.

Check any other path that relays router bodies with a fixed length too, e.g. `RouterDownloader`.

## What fixed it on desktop (to mirror, adapted to your code)
Desktop commits: merge of `t3/af9479fb` (`31e3fcd`) and `89b8b01`, in `browser/src/main/proxy/server.ts` (`relayBody`) and `headers.ts`.

1. **Re-frame the body; don't promise a length.**
   - When the response has a body (not HEAD, not 1xx/204/304), drop the router's `Content-Length`.
   - Relay the body either chunked or close-delimited. With `Connection: close` already set, close-delimited is the simplest on Android.
   - HEAD and 304 keep their described length.
2. **End early bodies cleanly.**
   - If the router closes before the declared length, finish the response normally with what arrived, so the WebView shows the page like a normal browser.
   - Log `short body: expected X got Y` into diagnostics / the copy report.
3. **Exceptions that stay strict.**
   - **Attachments:** a cut-off `Content-Disposition: attachment` download (e.g. a config backup) must still fail visibly and never be saved as if complete.
   - **Empty 200s:** a `200` that declared a body but delivered 0 bytes is dropped, so the user gets an error instead of a blank page.
4. **Long bodies:** bytes beyond the declared length are discarded, never relayed.
5. **Fallback to HTTPS.** If the HTTP load still fails with a broken-response error and the HTTPS port negotiated TLS, retry once on HTTPS.
6. **Honest error screen.**
   - A broken or garbled response is a new `bad-response` code: "<host> answered, but its page arrived broken".
   - It offers Try again / Open https / Copy report, not the "is it switched on / same network / scan" steps.
   - Reports print the error name, e.g. `ERR_CONTENT_LENGTH_MISMATCH (-354)`, not only the number.

## Tests that caught it on desktop (copy the idea)
A local fake router on 127.0.0.1 that:
- (a) sends `Content-Length: 1000` then 200 bytes and closes;
- (b) sends more bytes than declared;
- (c) sends a normal chunked and a normal fixed-length response, which must pass byte-identical;
- (d) answers HEAD or 304, which must have no body;
- (e) sends a cut-off attachment, which must fail.

## Not covered yet (desktop too)
The same fault on the HTTPS (TLS-bridge, raw pipe) path is not made lenient. It would show the new error screen.
