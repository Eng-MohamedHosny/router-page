# M3-core: the auto sign-in engine (2026-11-27)

Everything is in `mobile-app/app/src/main/java/.../signin/` and its tests in `src/test/.../signin/`.
**JVM-tested only:** nothing is wired into the app, nothing ran on a device or an emulator, and no
router was contacted. No dependency was added.

## Files
| File | What |
|---|---|
| `SignInOrchestrator.kt` | `session.ts` in Kotlin, plus the HTTP 401 path |
| `Binding.kt` | TOFU policy (`SignInPolicy`), `TrustBinding`, `BssidBinding` |
| `Contracts.kt` | `PageDriver`, `PageEvent`, `PinControl`, `CertSource`, events, outcomes, timings |
| `CredentialHelper.kt` | the document-start helper JS and the port messages (pure) |
| `CredentialChannel.kt` | the WebView side of the channel |
| `ModelRegistry.kt`, `GenericForm.kt` | `models.json`; the port of `generic.ts` |
| `Vault.kt`, `AndroidKeyStoreKeys.kt` | AES-256-GCM vault; Keystore key and `SignInStorage.open` |
| `SavedRouter.kt` | model and repository |
| `Origins.kt`, `Json.kt` | origins and addresses; a JSON codec (`org.json` is a stub in JVM tests) |

## Wiring
All calls are on the main thread unless said otherwise.

### Once per process
```kotlin
val storage = SignInStorage.open(appContext)          // files/signin/{routers,vault}.json
val models = appContext.assets.open("signin/models.json").use(ModelRegistry::load)
val certs = UpstreamCertStore()
// ProxyServer(listener = …), proxy threads:
override fun onUpstreamTls(info: UpstreamTlsInfo) =
    certs.record(info.host, info.address.hostAddress!!, info.port, info.certificateSha256)
val pin = object : PinControl {
    override fun arm(ip: String, port: Int, certSha256: ByteArray) = proxy.signInPin.arm(ip, port, certSha256)
    override fun disarm(ip: String, port: Int) = proxy.signInPin.disarm(ip, port)
}
```
Data extraction rules already exclude `files/`, so the vault is neither backed up nor transferred.

### Per router open (not per reload)
```kotlin
val channel = CredentialChannel(webView, models.submitFunctions)
channel.install(router.parsedAddress!!.helperOrigins())     // BEFORE the first load
val signIn = SignInOrchestrator(router.id, SignInDeps(
    routers = storage.routers, vault = storage.vault, models = models, page = driver,
    certs = certs, pin = pin, events = ::onSignInEvent, clock = SystemClock::elapsedRealtime,
    bssid = bssidSource, askBeforeSavedSignIn = { settings.ask }, log = RpLog::i,
), mainScope)                                               // Dispatchers.Main.immediate
// on close or switch, before the next router's orchestrator exists:
signIn.cancel(); channel.remove()
```
`CredentialChannel.install` returning false means no form sign-in on this WebView; the 401 path
still works.

### `PageDriver`
- `currentOrigin()`: the main frame's origin (a full URL is accepted). **During a main-frame 401
  challenge it must be the origin being loaded.** `webView.url` may still be the previous page then;
  track the in-flight URL (`loadUrl`, `shouldOverrideUrlLoading`, `shouldInterceptRequest` with
  `isForMainFrame`). Without it the challenge is skipped, because nothing says whether to pin.
- `isMainFrameLoaded()`: false from `onPageStarted` to `onPageFinished`.
- `evaluate(script)`: `suspendCancellableCoroutine` around `evaluateJavascript`; return the raw
  string it gives, or null.
- `openCredentialPort(origin)`: `channel.open(origin)`.

### Events into the orchestrator
| WebViewClient | Call |
|---|---|
| `onPageStarted` | `onPageEvent(PageEvent.Started(url))` |
| `onPageFinished` | `PageEvent.Finished(url)` |
| `doUpdateVisitedHistory` | `PageEvent.HistoryChanged(url)` |
| `onReceivedHttpError`, main frame only | `PageEvent.HttpError(url, status)` |
| `onReceivedError`, main frame only | `PageEvent.LoadError(url)` |
| `onReceivedHttpAuthRequest`, after the proxy gate said `NotProxy` | below |

```kotlin
signIn.onHttpAuth(host, realm) { reply ->           // called exactly once, maybe later
    when (reply) {
        is AuthReply.Supply -> handler.proceed(reply.user, String(reply.password))  // synchronously
        AuthReply.Manual -> showAuthDialog(handler, host, realm)                   // or cancel
    }
}
```
Child windows (`window.open`) are not covered: only the main router WebView.

### Events out (`SignInEvent`)
| Event | UI (desktop text) |
|---|---|
| `AskConfirmation(request)` | dialog; call `answer(…)` once (dismissed = `DENY`). Offer "allow and update" for `CERT_CHANGED` and `NETWORK_CHANGED`; without it these ask again next open |
| `SigningIn(user)` | "Signing in as …" |
| `SignedInAutomatically(user)` | "signed in as … automatically" (`user` may be empty) |
| `NotSupported` | "Auto sign-in isn't supported for this router yet" |
| `Captcha` | "This router asks for a code — sign in manually" |
| `Busy` | "Signed in elsewhere — sign out there or wait" |
| `PasswordNeeded` | ask to type the password again |
| `Finished(Failed)` | "Saved sign-in failed — sign in manually" |
| `Finished(Uncertain)` | "Couldn't confirm sign-in — check the page" |
| `Finished(Skipped/Declined)` | silent |

### BSSID opt-in
The UI reads the BSSID. Turn it on with `storage.routers.setBssid(id, bssid)` (false = unreadable),
off with `null`; pass a `BssidSource` returning the current one. It is only read for plain-http
routers that opted in.

## Deviations from desktop (and from the plan)
1. **Plain http** has no MAC address on Android: confirmed on every open unless the BSSID binding
   matches (plan §7). The saved "network" (gateway + subnet) rule does not exist.
2. **Page fingerprint for every model**, not just the generic one: title and password boxes (HG531,
   ZyXEL), the realm (401). A change asks. It is not updated when the certificate or access point
   differed and the user allowed only once.
3. **Credential delivery** is the MessagePort helper instead of `Runtime.callFunctionOn`. No `ready`
   within 1 s, or no channel, is `skipped`. If a navigation starts and no verdict follows within
   0.5 s, it counts as sent (desktop: the call rejects).
4. **Strings:** `WebMessageCompat` and `HttpAuthHandler.proceed` need a `String`, so one copy of the
   password per send cannot be zeroed. The `CharArray`/`ByteArray` copies are.
5. **Unreadable vault entry:** dropped, `PasswordNeeded`, `skipped` (desktop: `failed`). Nothing was
   sent, so nothing is paused.
6. **401 verification:** a main-frame finish with no error ≥ 400 and no second challenge for 1.5 s
   (desktop: the response status of the same URL; there any 4xx but 401/403 passed). Android gives
   no URL, so *any* further challenge from the host is a wrong password. A 401 only on a
   subresource after the page finished ends as `failed (no answer)`.
7. **A parallel challenge** while the question is still open gets `Manual` and changes nothing.
8. **Full-page verification** also waits when the page is still loading after the settle time, and
   queues navigations so none is lost between waits.
9. **The one search** is not used up by an error page or another host.
10. **No password saved:** the orchestrator does nothing at all (no probes, no "not supported").
11. **`cancel()` after a send** marks the sign-in unjudged, so the next open asks.
12. **Vault key reset** happens only when no other router's password depends on the key.

## Desktop doc mismatch
`docs/signin-manual-test.md` (generic form, A.3) expects a question on first use. `policy.ts` asks
nothing then (`genericQuestion` returns undefined), and this port follows the code. On Android a
plain-http router asks anyway.

## Limits and open items
- Not verified on a device: the helper in a real WebView with a real credential payload, the
  Keystore key (TEE and StrongBox), and the page fingerprint's stability on the real routers.
- A process killed between the send and the verdict leaves no mark, so the next open may send again
  (as on desktop).
- `CredentialChannel.handshake` stays only for M0's `rp.channelProbe` in `MainActivity`; it now
  answers `verdict=dom` (no model). Delete it with that debug hook.
- `mobile-app/README.md` still describes `signin/` as the M0 spike (outside this task's files).
- Manual tests on the real routers are the owner's (`docs/signin-manual-test.md` flows).
