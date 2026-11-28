# M2-wire: the screens are now the app

`AppActivity` is the launcher. `MainActivity` stays as the debug screen, `exported=false`. Both are hosts of
the shared session core in `session/` (see "Consolidation" below).

## Layout (`ui/app/`)

| File | What |
|---|---|
| `Navigator.kt` | The screen stack, the app sheets, and `backAction` (what system back does). Pure. |
| `TabsModel.kt` | Tabs, limits (4, or 2 on low RAM), which background tabs to discard. Pure. |
| `PageModel.kt`, `Presentation.kt` | Addresses and chips, the loading checklist, toasts, scroll and zoom rules, cards, diagnostics. Pure. |
| `BrowserTab.kt` | One tab: a `RouterSession` and what the screens show about it (cover, find, zoom, download, discard/restore). |
| `AppController.kt` | Tabs, routers, onboarding, discovery, status dots, editor, downloads, back. |
| `AppRoot.kt`, `RouterTabScreen.kt`, `RouterPageView.kt` | Controller state to the stateless screens. |
| `AppPrefs.kt` | Settings. |

Edits outside `ui/app`, all additive:

- `StartScreen`: `StartUiState.hero` (the hero picker), `startHeroSpec` and a test tag (the splash hand-off).
- `SplashScreen`: the `DF` concept, the landing on the hero, reduced motion.
- `RouterToast.Message` (messages the boards have no toast for).
- `FindOnPageBar(autoFocus)`.
- The manifest, `strings_app.xml`, `themes_app.xml`.

No new dependencies.

## Owner decisions (2026-11-28)

- **Tab count:** option 1 is final (it already was the default).
- **Splash `DF`** is the default. Timeline, in the board's keyframe percentages of its 4.2 s cycle, played in 1.5 s:

| Part | From | Keyframes |
|---|---|---|
| Blobs | F `fBlob` | 0-30 % (B 0.15 s later) |
| Pane appears / grows into the card | F `fPane` | 8-26 % / 44-66 % |
| Icon + "Router Page", letter spacing .35em to -.01em | F `fWord` | in 14-32 %, out 44-54 % |
| Router and glow land on the hero | D `dRouter` / `dGlow` | D's 40-62 % moved to **44-66 %**, so it is exactly the pane's growth; fades in 44-54 % |
| Top bar skeleton | D `skIn` | 50-62 % moved to 54-66 % |
| Card skeleton | F `fIn` | 62-76 % |
| Strip skeleton | D `skStrip` | 60-74 % moved to 64-78 % |

- **No jump:** the start page exposes `startHeroSpec`, and D and DF end on exactly that rect (status bar
  included, small phones too). `SplashHandoffTest` compares the two at 360x800, 320x640 and 412x892.
- Where DF and D leave the board for that reason: the end card takes the start card's top and sides (16 dp, 12 on
  small phones, not 14), the glow ends at the start page's size, place and strength (not 60 %), and the start pose
  is D's centre (351 dp below the status bar) and size.
- The splash lands on whichever hero is picked in Appearance.
- **Reduced motion** (animator duration scale 0): the end state for 0.3 s, no animation.
- **Comparing on the phone:** debug builds have "Splash (debug): DF D F" under Settings > Appearance. Tapping one
  plays it over the start page and keeps it for the next cold start. Release builds always play `DF`.

## The page stays covered while it signs in (owner, 2026-11-28)

The owner saw the login page appear and then get filled. Now, for a saved router with a password, the
"router wakes up" screen stays on top while the page loads and signs in underneath (`mayReveal`):

| What happens | The page appears |
|---|---|
| success | signed in, with the strip and the "Signed in as …" toast |
| failed, uncertain, skipped, not supported, captcha, busy | the login page, with the matching toast |
| a question (plain HTTP, certificate changed, …) | after the answer's outcome |
| the engine finds nothing to fill and says nothing (already signed in) | once it has left the page alone for 1.2 s |
| none of these | after 20 s anyway (restarted when the credential is sent) |
| no saved sign-in | at the first finished page |

- The silent case: the engine reports it through `SignInDeps.searchEnded` (`SearchEnd`). Signed in already,
  or no login form: the page appears as soon as the page is finished and the engine says so. A page that is
  not searched (error status, another host) appears after 1.2 s unless it moves on.
- A skipped sign-in now says "Not signed in — sign in manually" (the engine has no wording for it).
- A discarded tab that reloads and may still sign in is covered the same way.

## Behaviour worth knowing

- **Session wipe with tabs (plan §5).** The cookie jar is shared by every WebView, so:
  - no other router open: everything is wiped, exactly as before;
  - other routers open: only that host's cookies and storage, so the others stay signed in;
  - the same saved router in two tabs: shared session;
  - another saved router (or a typed address) at the same IP: that host's cookies are expired first.
  - Host-only wiping expires cookies of path `/`; a cookie with a narrower path survives until the full wipe.
- **Sign-in (plan §7)** is the engine as before. Added around it:
  - at most one automatic sign-in in flight per saved router (a second tab gets none);
  - the certificate pin is reference counted, so one tab cannot disarm another's;
  - a discarded tab that reloads makes no second attempt;
  - a tab with a question, a 401 or a credential in flight is never discarded.
- **Questions.** The M7 sheet is used for the usual plain-http question. The other reasons (certificate,
  access point, page or form changed, and "ask before saved sign-in" over https) use a card with the
  engine's own wording (`SignInText.confirm`), including "Sign in and trust it" where offered before.
- **"Remember for this router"** on the 401 screen saves only after the router accepted the password. For a
  typed address it adds a router named by its address.
- **Typed addresses** never sign in, even when they match a saved router (as before).
- **Warnings** (anything but the plain first question): "Not now" is the filled button.
- **Memory:** 3 live WebViews (1 on low RAM); more are discarded least recently used first, and all
  background ones on memory pressure.
- Activity recreation (locale or density change) and process death lose the open tabs.

## Found while testing

1. **Fixed (plan §18, `authgate-notes.md`):** Chromium's HTTP auth cache survives the session wipe. The proxy
   gate is now wired into the session core.
2. **The error board has no tab button**, so from an error page the switcher is reachable only after Back.
3. A saved router typed as `host:port` of a TLS-only port is opened over http and waits for the proxy's 60 s
   timeout (real routers answer on port 80 and redirect).
4. Zooming in scrolls the page, which hides the top bar like any scroll down (as before; swipe down shows it).

## Consolidation: the shared session core (`session/`)

One implementation of everything security-relevant; `AppActivity` (through `AppController` / `BrowserTab`)
and the debug `MainActivity` only present it.

| File | What |
|---|---|
| `RouterSession.kt` | One router window: main WebView and popups, client and chrome setup, open / close / suspend / reopen, the one sign-in, 401 and "remember", the HTTP auth gate calls, page errors, external-link filter, renderer-crash recovery. |
| `RouterSessionHost.kt` | What a screen has to present. All callbacks have defaults except external links. |
| `RouterSessions.kt` | Per Activity: startup wipe and `ready()`, wipes between routers, the counted pin, one sign-in per router. |
| `SessionIsolation.kt` | **The only place** router WebViews are made (`RouterWebViews`) and wiped (`Wipes`, the only caller of `SessionWipe`), with the wipe rules. Every wipe also disarms the HTTP auth gate. |
| `HttpAuthGate.kt` | The app side of §18: note, arm, disarm + close tunnels, disarm all. One per process (`RouterTransport.httpAuth`). |
| `SavedRouterEdits.kt` | Save / forget / delete: ends the router's opens, disarms its host, zeroes the typed password. |
| `ExternalLinks.kt`, `DebugSwitches.kt` | Confirmed public links and starting other apps; `rp.directDial` / `rp.allowLoopback`. |
| `RouterTarget.kt`, `SharedPin.kt`, `UpstreamTlsRecords.kt` | What is open and its first URL; the counted pin; the proxy's TLS facts per host:port. |

Every duplication listed here before is resolved:

| Was duplicated | Now |
|---|---|
| WebView / popup creation, client setup | `RouterSession`, `RouterWebViews` |
| open / end session / create sign-in | `RouterSession` |
| the HTTP auth block | `RouterSession` |
| renderer crash, retry, reload | `RouterSession` |
| external links | `ExternalLinks` |
| saved-router edits | `SavedRouterEdits` |
| startup wipe and proxy readiness | `RouterSessions.start` |
| the saved router's first URL | `SavedRouter.startUrl()` |
| the second LAN tracker and dialer (`AppNetwork`, deleted) | `RouterTransport.networks` / `dialer` / `resolver` |
| debug extras | `DebugSwitches` |

Hooks added (the former "missing hooks"):

| Hook | Where |
|---|---|
| Negotiated TLS per (host, port): version, cipher, certificate, rung | `RouterTransport.upstreamTls()`, fed with the pin's `upstreamCerts` by one listener. The second TLS handshake is gone. |
| LAN networks, dialer, resolver, TLS ladder | `RouterTransport`; discovery and `RouterDownloader` use them (downloads share warm rungs) |
| Load progress and file chooser | `RouterWebView.Chrome` (`AppChromeClient` deleted) |
| Scale changes | `RouterClient.onScaleChangedCallback`; `ZoomTracker` shows pinches in the menu's number |
| "Nothing to sign in to" | `SignInDeps.searchEnded(SearchEnd)`; no policy change |
| `tools/m0-gates.sh` | debug builds export an alias, `.DebugActivity`; release scenarios type on the app's start page |

**HTTP auth gate wiring (§18):** `challenged` on every router challenge; `arm` before the automatic and the
typed answer; `disarm` (with `closeTunnels`) on leaving a router (close, switch, unless another tab has the
same router open), on every wipe, on Forget / delete / a changed sign-in, on a failed sign-in and when an
answer is challenged again. A discarded background tab stays armed, like its cookies.

Behaviour that differs from before:

- Debug screen only: editing a saved router ends its open only when what may be sent changed (the app's rule);
  after a renderer crash the open stays the open router; nothing is shown while no router is open.
- The app: leaving a Basic/Digest router (also one opened by a typed address) means signing in again, which
  is §18's point.

**Verified (2026-11-28):**

- `SignInFlowTest` 11/11 on `rp-api36`; new `AuthGateFlowTest` 5/5 (Basic and Digest, https and plain http:
  reopen after close is challenged again; after Forget the router receives nothing until the user types; the
  typed answer does not outlive the close; a wrong password is exactly one attempt and the typed one passes).
  Run it like `SignInFlowTest` (`m3wire-notes.md`), with the class name changed. API 24 was not run.
- The release APK was installed and launched on the emulator (`tools/m0-gates.sh … release-https`): the mock
  opened from the start page, `TLS 1.0`, every page probe ok.
- `AppActivity` smoke on the bound Wi-Fi against the mocks: saved HG531 covered until success, one attempt,
  `TLS 1.0` badge and Diagnostics from the proxy, zoom 100 → 125 → 150 %, a page with no form shown when the
  search ends. No real router was contacted.
- Emulator: right after boot, reinstall or data clear the first start can still fail with "failed to complete
  startup"; wait for I/O to settle (`/proc/pressure/io`) before running anything.

## Verification (M2-wire, before the consolidation)

- **Gate (once, final code):** `testDebugUnitTest assembleRelease`: **482 tests, 52 suites, 0 failures, 0
  skipped**; `lintVitalRelease` passed.
- **Release APK:** 2,788,528 bytes (2.66 MiB). It was built but **not launched on a device**.
- New JVM tests: `ui/app/NavigatorTest`, `TabsModelTest`, `PageModelTest`, `SplashHandoffTest`; snapshots in
  `app/src/test/snapshots/wired/` and `screens_a/m1b_splash_df_*`.
- **Emulator smoke** (`rp-api36`, debug build, bound Wi-Fi, no `directDial`), against the JVM mocks at
  10.0.2.2. No real router was opened, and only the mocks' own test credential was typed. It appeared in no
  log and no plain file. Screenshots in `m2wire/`:

| Checked | Shot |
|---|---|
| `DF` splash into the start page, no jump | `00` |
| onboarding (welcome, typed address, save, done) | `02`-`06` |
| start page, light and dark | `08`, `19`, `31` |
| loading checklist, then the https page with `TLS 1.0` and the strip (307, wss, subresources) | `09`, `10` |
| menu, My routers, router menu, Add | `11`-`14`, `17b` |
| **saved router: covered until success** (frames of a screen recording), signed in | `15`, `16` |
| wrong mock password: login page revealed; asks next time; "Wrong password" toast | `16b`-`16d` |
| unreachable address, error page, scan | `17`, `18` |
| tabs, the 4-tab limit, "Reloads on open", "Reloaded" | `20`-`20c` |
| HTTP 401 prompt; plain-http "Sign in to …?" | `21`, `23` |
| diagnostics, find on page, download through SAF (`config.bin`, 256 B), Appearance | `25`-`27`, `29` |

- Emulator caveats: on this PC the AVD is very slow. Right after boot or reinstall the first start failed with
  "failed to complete startup", as GMS, the keyboard and Messaging also did. A cold start took 5.7 s against
  5.1 s for Android Settings. App PSS with three live WebViews was about 190 MB (debug build; plan §10 targets
  are for release and were not measured).
- Not checked on a device: popups, uploads, the external link dialog, the certificate-changed question
  (snapshot only), ZyXEL-like SPA sign-in in the new UI, reduced motion, API 24.

## Not wired / not available

- `BlobDownloadChannel` (`blob:` downloads) and POST-backed downloads.
- BSSID silent sign-in: the option is hidden, because the app does not declare fine location.
- Security toggles other than "ask before saved sign-in" are shown on and say "Always on in this version".
- Settings › General, Help and feedback, Privacy, Licences: "Not available yet".
- Onboarding's local-network step: "Allow" only advances (no runtime permission at targetSdk 36).
- The Wi-Fi name and subnet in error and empty pages (no SSID by design).
- Turntable hero and LED wake-up frames (still images).
