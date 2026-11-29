# Router Page Android: status (2026-11-27)

The mobile orchestrator's working memory. Desktop status is in `docs/STATUS.md`; the process is in `docs/ORCHESTRATION.md`.

## Scope
- Only `mobile-app/` and `docs/mobile/`. Another orchestrator works on `browser/` and `docs/` in the same checkout.
- Desktop assets and logic (tokens, router art, sign-in scripts, IE shims) are **copied**, never edited in place.

## Fleet
- Debater: Gemini 4 Neon, thought_level high (provider `antigravity`). The ONE mobile debate thread:
  - `thread:delegated-task:command%3Amcp%3A5b0adc61-3294-4254-90ac-f30171bf1637%3Adelegate-task%3A4c2aa127-0fe8-4a5f-8179-06ddbbaf89cc`
- Implementer: Claude Sonnet 5.5 at effort high (`claudeAgent_2`), in worktrees.
- Second implementer (the owner's OK, 2026-11-27): Gemini 4 Neon, thought_level high, for parallel work that doesn't overlap, in its own worktree.
  - It's always a NEW `delegate_task`, never the debate thread.
  - Its commits end with `Co-Authored-By: Gemini 4 Neon <noreply@google.com>`.

## Toolchain on the dev PC
- Android SDK: `F:\Android\Sdk` (`ANDROID_HOME`); adb on PATH.
- JDK: the Android Studio JBR (`JAVA_HOME`).

## Round 0: plan (AGREED 2026-11-27)
- `docs/mobile/android-plan.md` v2 + §16: Neon said AGREED after 2 rounds.
- **Stack:** native Kotlin + Compose + System WebView.
- **Transport:**
  - ProxyController → an in-app loopback MITM proxy (realm-token 407 auth);
  - upstream: the bctls TLS ladder (no-RI);
  - downstream: bctls TLS 1.2 ECDSA.
- **Networking:** Wi-Fi/Ethernet network binding; strict LAN-only.
- **Credentials:** a MessageChannel credential channel; a Keystore vault.
- **Platform and distribution:** minSdk 24; APK ≤ 12 MB; GitHub APK first, then Play.
- Waiting for the owner's go-ahead. Owner actions for M0–M1:
  - choose the package id;
  - start developer verification;
  - generate the release key.
- Next: M0 spike (hard gates in §14).

## Round 1: M0 spike (started 2026-11-27)
- The owner said go. Delegated to Sonnet 5.5 (high) in a worktree: thread `thread:delegated-task:command%3Amcp%3Ab0308beb-6aea-4585-8127-7b30f42b1b0d%3Adelegate-task%3A76c7ce24-ec59-4871-8144-e749c4934dfc`.
- The output goes to `docs/mobile/m0-findings.md`, one PASS/FAIL per gate.
- The owner accepted Chrome-style mobile tabs (a tab-count button, a switcher grid, new tab = the start page, 4 tabs max, 2 on low-RAM phones). `docs/mobile/design-brief.md` went to Claude Design; screens are expected for M2.
- Provisional applicationId: `io.github.engmohamedhosny.routerpage`. The owner still has to confirm it.
- **Paused 2026-11-27:** the Sonnet implementer hit the Claude weekly limit (it resets Dec 1, 00:00 Cairo).
  - Its partial M0 work (48 files: the proxy, bctls ladder/downstream, CA, cert policy, proxy auth gate, credential channel, JVM mock routers, unit tests, `tools/m0-gates.sh`) is saved as WIP commit `553b9b7` on branch `t3/a46f7d87`.
  - Its emulators (`rp-api24`, `rp-api36`) and the mock JVM were stopped.
  - No gate results recorded yet (`m0-findings.md` doesn't exist).
- **Resumed 2026-11-27 15:41:** the implementer thread is running again on Sonnet. It was told to restart its emulators and mock, and to build on WIP `553b9b7`.
- **Parallel (Neon):** `tools/copy-assets` (desktop sign-in models → `assets/signin/models.json`, IE shims → `assets/compat/`, with a drift check) and `tools/tokens-to-kotlin` (→ `ui/theme/Tokens.kt`). Thread `thread:delegated-task:command%3Amcp%3Ae71f5b96-c623-422f-9caf-9363903830db%3Adelegate-task%3Aabe3a61e-bf23-4fd5-95a0-3e7d44e709b6`.
- **Merged** Neon's tools (`b377ec5`):
  - `tools/copy-assets.mjs` → `assets/signin/models.json` (hg531, zyxel-spa, generic-form; origin placeholder `"__RP_ORIGIN__"` including its quotes) + `assets/compat/ie-shims.js` + `SOURCE.json` drift hashes;
  - `tools/tokens-to-kotlin.mjs` → `ui/theme/Tokens.kt`.
  - 11/11 node tests pass; both `--check` runs are OK.
  - Note: the desktop `router-shims.ts` is now only a probe (no IE shims), so `ie-shims.js` (probe off) is currently a no-op. That's faithful to the desktop.
- **Merged** Neon's platform research (`c36d242`), folded into plan §17. M0 was told: proxy-auth host is "127.0.0.1" with no port, wss rides the auth cache, webkit 1.18.0, no ACCESS_LOCAL_NETWORK while targetSdk is 36. **Owner action:** a Google Play Console account ($25 once) before January 2027, for developer verification.

## Round 2: M0 merged, M1 started (2026-11-27)
- **M0 merged** (`d8933f8`): all 7 gates PASS (`docs/mobile/m0-findings.md`).
  - My gate after the merge: 30/30 JVM tests, the release APK at 1.65 MB, both tool `--check`s OK.
  - I checked the real-router screenshots myself: the HG531 login on API 24 and the ZyXEL login on API 36 both render.
- **API 24 note:** the stock API 24 image ships WebView 53, so testing used WebView 113 installed into the `rp-api24` AVD. The "WebView too old" screen is still untested.
- **AVDs** live in `F:\DevCaches\rp-avd`. Only one emulator at a time (the PC has under 3 GB free RAM).
- **Still open from M0:** the HG531 on the owner's own phone (read-only).
- **M1 split:**
  - **M1-A, Sonnet: the proxy core** (framing, network binding/VPN lockdown, typed `X-RouterPage-Error` codes, SignInPin, WS idle timeout, the mock suite). Thread `thread:delegated-task:command%3Amcp%3A4d474815-bc0d-449b-b569-3e4ca4b3d407%3Adelegate-task%3Aa880a7db-0fbb-495f-a9ae-16b08606f6d2`.
  - **M1-B, Neon: the WebView layer** (`shouldInterceptRequest` pre-filter, external links, settings incl. autofill off, child windows, `onRenderProcessGone`, manifest/backups, release log redaction, error mapping). Thread `thread:delegated-task:command%3Amcp%3A4d474815-bc0d-449b-b569-3e4ca4b3d407%3Adelegate-task%3A25093888-b567-40ae-9ee0-438055f31037`.
  - Afterwards I wire the A/B APIs into `App.kt`.
  - The Play internal-track scan waits for the owner's Play Console account.
- **M1-A merged** (`4f65a9d`): framing, `net/` (NetworkTracker, LanDialer, VPN lockdown), typed `X-RouterPage-Error` codes (+ `bad-response`), `proxy.lastFailure(host, port)` for CONNECT refusals that Chromium hides, SignInPin, WS idle timeout, mocks.
  - 111/111 JVM tests.
  - Not wired into `App.kt` yet (that waits for M1-B), and NetworkCallback is unverified on a device.
  - Open: the API 24 emulator may have no virtual Wi-Fi, so it may need `DirectDialer` in debug builds.
- **M3-core started (Sonnet):** the signin engine (registry, orchestrator, credential channel, 401, Vault, TOFU binding, SavedRouter repo), behind `PageDriver`/`PinControl` interfaces. Thread `thread:delegated-task:command%3Amcp%3Ab813949a-9dc4-4b2c-82af-859df8a58bca%3Adelegate-task%3Ab631dbdb-9958-4dfe-912e-7bdf41fc33d1`.
- **M1-B merged** (`37de037`): pre-filter, external-link confirm, hardened settings (autofill off), child windows, render-gone recovery, manifest/backups, release log redaction, error panel.
- **Wired A+B myself** (`32ca929`): `RouterTransport(context)` uses `NetworkTracker` + `LanDialer` (switchable to `DirectDialer` in debug via `rp.directDial`), `errorFor` → `proxy.lastFailure`, `signInPin` exposed.
- **M3-core merged** (`98107d1`): the signin engine, 87 tests. No password in any evaluated script (spot-checked).
- **Gate after the merges:** 225/225 JVM tests, release APK 1,687,863 bytes.
- Committed the owner's design-brief edits (`a9e1631`): style = the final desktop boards only, Sky blue (less purple), Plus Jakarta Sans, tabs confirmed.
- **Running now:**
  - **M3-wire (Sonnet):** the signin engine into the WebView + a debug saved-routers UI + emulator tests against HG531/ZyXEL-like mocks + `docs/mobile/signin-manual-test.md`. Thread `thread:delegated-task:command%3Amcp%3A3be42c4a-ec7a-4beb-85bf-6edd6d275990%3Adelegate-task%3A6d6fdb04-ef9f-4fa3-9f02-c07bf732c604`.
  - **Discovery (Neon):** `discovery/` Gateways + Prober + Check connection. Thread `thread:delegated-task:command%3Amcp%3A3be42c4a-ec7a-4beb-85bf-6edd6d275990%3Adelegate-task%3A528f6f11-9f20-4d34-afcd-8a16731c5445`.
- **Discovery merged** (`dbe9766`): `discovery/` Gateways + Prober + checkConnection. 260/260 JVM tests.
  - Real routers (read-only, GET / + one handshake):
    - HG531: TLS 1.1 AES256-SHA, title "Login";
    - ZyXEL: TLS 1.2 via BcTlsCrypto (the desktop JDK lacks RSA-PSS; Android is fine per M0).
- **Running (Neon):** `downloads/` (proxy-path downloader, Content-Disposition, SAF helpers, opt-in blob channel, upload chooser mapping, a POST-download design) + the `net/` cellular/defaultGateways tweaks. Thread `thread:delegated-task:command%3Amcp%3A3b62b9c5-890f-43b2-8c69-174b20082adb%3Adelegate-task%3Acf5cb8bb-4e95-4aca-971f-c014834bd5b2`.
- **Downloads merged** (`67b58f9`): `downloads/` (RouterDownloader via the proxy path, sharing `proxy.ladder`; Content-Disposition; SAF helpers; opt-in blob channel; upload chooser) + `net/` cellularActive/defaultGateways. 286/286 JVM tests. **Not wired yet** (after M3-wire).
- **Running (Neon): M2 foundation:** RouterPageTheme (Sky default, Plus Jakarta Sans), glass components from the final desktop boards, screenshot tests. Thread `thread:delegated-task:command%3Amcp%3Abbead7a1-c468-4b95-8872-2c690905a1e5%3Adelegate-task%3A5e8cae3f-6baf-4c9b-9a2b-1fd176af8eab`.
- **M2 foundation merged** (`efa8d14`): RouterPageTheme + glass components + 28 Roborazzi snapshots (checked the gallery myself: Sky style, the same product as desktop). 318/318 JVM tests.
- **Sonnet hit the 5-hour limit** (resets 22:40 Cairo) mid M3-wire. Its WIP is saved as `c34c50f` on `t3/30543b8d` (RouterSignIn, MainFrameTracker, BSSID source, sign-in mocks, androidTest harness). Resume it after the reset.
- **Mobile design ready** (owner, Claude Design/Opus). Waiting for its export into `docs/mobile/design-handoff/`, then Neon implements the M2 screens on the foundation.
- **M3-wire handed to Neon** (it merges Sonnet's WIP `t3/30543b8d` and finishes it). Thread `thread:delegated-task:command%3Amcp%3Aa981633b-c0d1-48b9-9bb9-3a3d1345e4a0%3Adelegate-task%3Ae9933e12-da2a-4694-837c-48b9994de3a4`. When Sonnet is back, don't resume its old M3-wire thread; give it the next task instead.

## Round 3: mobile design arrived (2026-11-27)
- I imported the owner's canvas (https://claude.ai/artifact/MG98ywK1oCtEuuZMWLRL16) into `docs/mobile/design-handoff/` (`cdeb7cf`): 13 boards, 8 router webp images, the Router3D bundle, and HANDOFF.md.
- **Owner: English only for now** (no Arabic strings or screens; layouts stay RTL-safe).
- **Owner picks pending:** the splash concept (D/E/F) and the light tab-count option (1/2/3). Both are built behind switches; defaults are D and 1.
- **Running (all Neon):**
  - M3-wire finish. Thread `thread:delegated-task:command%3Amcp%3Aa981633b-c0d1-48b9-9bb9-3a3d1345e4a0%3Adelegate-task%3Ae9933e12-da2a-4694-837c-48b9994de3a4`.
  - M2 screens A (start/topbar/tabs/routers/addedit/loading/splash/icon, owns `ui/components`). Thread `thread:delegated-task:command%3Amcp%3Adcd3425a-617b-4afb-8fd1-9a8d647388f5%3Adelegate-task%3A0611d24b-eb26-4e91-85b7-815a86172ca6`.
  - M2 screens B (onboarding/errors/sheets/settings/dialogs). Thread `thread:delegated-task:command%3Amcp%3Adcd3425a-617b-4afb-8fd1-9a8d647388f5%3Adelegate-task%3A790c7005-2a48-4741-b336-4788bfca3510`.
- **Next:** wiring the stateless screens into real navigation (Sonnet, after 22:40), after M3-wire merges.

## Round 4 (2026-11-28)
- **Overnight, ~07:42:** a restart cancelled 3 Neon tasks.
  - M3-wire was almost done. I committed its last changes (`320beba`; JVM gate 330/330, release APK 1.79 MB) and merged it (`9fc1bea`).
  - It includes the debug saved-routers UI and `docs/mobile/signin-manual-test.md`.
  - The emulator sign-in tests (`SignInFlowTest`) are being run by me now.
- **M2 screens A** had made little progress (the icon + images, WIP `f786220` on `t3/58a47292`). Restarted on Sonnet. Thread `thread:delegated-task:command%3Amcp%3A966412b7-395b-431f-ba72-c2e36dc606e0%3Adelegate-task%3Ab3951e05-fa27-4f59-9a49-54119630e946`.
- **M2 screens B** (Neon) restarted by itself and is running.
- **Owner rules added to HANDOFF:**
  - exact numbers from the board source (1 px = 1 dp);
  - the Arabic rows = the dark-mode style reference only.
- **Emulator gate for M3-wire (my run on rp-api36):** `SignInFlowTest` 2/11 pass.
  - All 9 failures are "no view tagged rp-*" (a UI lookup in the harness).
  - The mocks did receive sign-in traffic.
  - The password-leak test (z1) PASSES.
  - Fix delegated to Neon: thread `thread:delegated-task:command%3Amcp%3A966412b7-395b-431f-ba72-c2e36dc606e0%3Adelegate-task%3A98e58aa6-de1d-4b99-b6fc-7289dea53b5e`.
  - No APK for the owner until this passes.
- **M2 screens B merged** (`6278f18`): onboarding (6 steps), 9 error variants (mapped from the proxy codes), the ⋮ menu/diagnostics/find sheets, Settings/Appearance/Security/About, dialogs + empty states; 56 snapshots. 387/387 JVM tests.
  - I checked errors_cant_reach (light) and onboarding welcome (dark): they match.
  - **Polish later:** some body text looks too tightly tracked (word gaps narrow); check the letter-spacing on body styles.
- **Revyl CLI** (added by the owner, `~/.revyl/bin/revyl.exe` v0.2.94; not on the bash PATH).
  - Cloud real-device testing.
  - **Plan:** UI/regression flows (onboarding, screens, navigation, error pages, crash checks) across real Android versions and cheap/low-RAM devices.
  - **Limit:** cloud devices can't reach the owner's LAN routers or the PC's mocks, so router traffic stays on the emulator and the owner's phone.
  - **Logged in** (the owner approved it): Free plan, 1,200 Android-emulator minutes per month (resets Dec 28), 2 devices at once, no card, so no charges.
  - Cloud Android emulators only, no real phones.
  - Use it sparingly: only on the wired app (after M2-wire), for UI flows and crash checks.
- **M2 screens A merged** (`6456a11`): start, router-view top bar, tabs, routers, add/edit, loading, sign-in prompts, toasts, splash D/E/F, launcher icon; 49 snapshots.
  - Gate: 436/436, release APK 1.90 MB.
  - I checked start (light) and My routers (dark): they match the boards.
- **Icon:** the owner chose the bigger mark (~77% of the icon, the layer spec). Keep it as built.
- **Running:**
  - M2-wire (Sonnet): a new launcher `AppActivity` + `ui/app/**`; MainActivity stays a debug activity for the harness. Thread `thread:delegated-task:command%3Amcp%3A8fc059e2-cb3b-4b2d-80d7-942d67df1685%3Adelegate-task%3Ac3c7e6c9-5b8b-4950-9f99-5b1aa318d895`.
  - Neon: the SignInFlowTest fix (cause: the emulator screen was off/locked; a1 passes now).
- **Owner (2026-11-28):** tab count = option 1 (final). Splash: torn between D (the 3D router + its smooth hand-off) and F (name + icon), so a hybrid **DF** (F opening → D ending) is being built as the default; D/F stay selectable so he can compare on his phone.
- **SignInFlowTest fix merged** (`a90da84`): 11/11 pass on API 36 (twice) and API 24. The cause was system ANR dialogs + a sleeping screen on the headless emulator (harness fix), plus a real bug: findForm gave up on the HG531 when the first probe timed out on a slow first render (fixed, with a test). 437/437 JVM tests. A debug APK for the owner's phone test is built at `mobile-app/app/build/outputs/apk/debug/app-debug.apk` (debug UI; the designed screens arrive with M2-wire).
- **Owner tested the debug APK on his phone (2026-11-28): auto sign-in WORKS on his real router.** UX note: the login page was visible before the fill, so M2-wire must keep the Loading screen on top until the sign-in outcome is final (sent to Sonnet).

## Round 5: the real app (2026-11-28)
- **M2-wire merged** (`517e5d0`):
  - `AppActivity` is the launcher; `MainActivity` is a debug-only activity.
  - Splash DF (default) → onboarding → start → router view, with tabs, discovery, covered sign-in (verified on the mock HG531: the login page is never visible), errors, diagnostics, settings, downloads/uploads.
  - Gate: 483/483. Release APK 2.66 MB. Debug APK for the owner: `mobile-app/app/build/outputs/apk/debug/app-debug.apk`.
- **Security gap found** (pre-existing): Chromium's in-memory HttpAuthCache keeps Basic/Digest credentials after the session wipe or Forget, until the process dies. The fix design (WebView Multi-Profile per session + a proxy-side `Authorization` strip as the fallback) is in debate with Neon (round 3).
- **Running:** Sonnet consolidates the duplicated session code into one core + adds the missing hooks (proxy TLS info instead of the second handshake, the signed-in outcome, Chrome hooks, `m0-gates.sh`). Thread `thread:delegated-task:command%3Amcp%3A13af5e0e-0594-43a1-a0f4-b777f55832d3%3Adelegate-task%3A3e171adc-e97a-41a4-8cad-5be6816a5f53`.
- **Owner feedback round 1** (13 items, `docs/mobile/feedback-round1.md`). P-3D (Neon: interactive 3D via a locked-down WebView + three.js, splash rework, visual fixes) is running: thread `thread:delegated-task:command%3Amcp%3A26451df4-b4ff-474d-85ca-16df25dab2bd%3Adelegate-task%3A01b810ce-4dd2-484a-8982-ebc0750aa811`. P-UX (Sonnet: sheets, animations, tabs swipe, address-bar editing, suggestions, onboarding fields) starts when the consolidation merges.
- **Neon hit its quota** (resets ~1h15m after 11:11 UTC).
  - P-3D got no work done; it will be re-delegated after the reset.
  - The auth-gate proxy side was at its final gate. I reviewed it (AuthGate + GatedMitmRelay; a Basic/Digest-only strip, canonical host, coupled close), ran the gate (501/501) and merged it (`71b2a4c`).
- **Sonnet's consolidation run crashed** (process exit). WIP saved as `c3dbd53`. It was resumed, with an extra task: wire the §18 call sites in the new session core.
- **Consolidation merged** (`0b89148`): `session/` core, proxy TLS info (no second handshake), the §18 call sites wired, AuthGateFlowTest 5/5, SignInFlowTest 11/11. Gate: 512/512. **Owner rule (2026-11-28): all UI work → Sonnet; non-UI work → Neon.**
- **Neon non-UI merged** (`bec92a4`): the router-switch wipe gap is fixed (the previous host is wiped + disarmed on an in-tab switch); §18 tests complete (AuthGateFlowTest 8/8, SignInFlowTest 11/11 on API 24). 520/520 JVM. **Sonnet** P-UX + P-3D hit the 5-hour limit (resets 15:40 Cairo); an automatic resume is scheduled at 13:45 UTC.

## Round 6: instabox machine, night run (2026-11-28/29)
- Work moved from the Windows PC to the instabox Linux machine (no KVM → no emulator; UI checks on Revyl cloud emulators, videos in `docs/mobile/pux/`, `docs/mobile/p3d/`).
- **P-3D polish merged** (`9eb8aec`): still picture < 3 GiB / lowRam / no WebGL, 512 px textures, splash card from the first frame, 50 ms step cap so the flight always plays (Revyl 3/3). RAM before/after still to measure on a phone.
- **P-UX merged** (`1293b6b`): sheets, motion, tab swipe + Undo, address editing, chips, onboarding sign-in fields (Revyl-checked).
- **ZTE H168N short body** (debated with Neon, AGREED round 2):
  - A (`eca0f00`): fixed-length bodies re-framed as chunked; clean short EOF finishes + is reported; IO error = RST, never a fake complete 200; attachments strict; empty 200 → bad-response; diagnostics carry short body + `net::ERR_*` name, no host.
  - C (`ed0a639`): error page gets Open https / Copy report and the normal top bar; start hint `e.g. 192.168.1.1`.
  - B (`b4c18d6`): one-time https fallback (GET, http, port 80) after an active :443 TLS probe.
  - Neon ran out of quota twice and ended turns before testing; I fixed compile errors, ran tests and committed.
- **Lint** now passes (pre-existing opt-in errors fixed, MissingTranslation off for English-only).
- **Gate** (what this machine can run): 597/597 JVM, lint OK, release APK 3.55 MB, debug APK 18.6 MB. Not run here: instrumented tests (SignInFlowTest, AuthGateFlowTest), release-minified TLS test, router smoke.
- Revyl final check (`main-0368c81-debug`): start, error page actions, Copy report, address edit on the error page, Open https.

## Round 7: owner feedback on round 6 (2026-11-29)
- **Pages filled** (`580d56a`, Sonnet): About with the author card (photo, "Created by Eng. Mohamed Hosny", GitHub + LinkedIn, from the desktop About), Help & feedback, Privacy, Open-source licences, Settings → General (welcome tour). Full licence texts still to add before a public release.
- **Router art** (`82731ad`, Sonnet): all 22 desktop router images + 2 drawn icons, generated catalog (`tools/gen-router-art.mjs`, drift test), LED patterns boot/chase/traffic/wifi like the desktop CSS; pickers grouped Photo/Isometric/Drawn; old icon ids mapped. 3D stays one model. LEDs seen blinking on Revyl.
- **Shared debug signing key** in the repo (`2322fe9`), same cert as round 6: APKs from any machine install over each other.
- APK size: the 17-18 MB file is the debug build; the R8 build is 3.8 MB and is now released too.
- Gate: 635/635 JVM, lint OK. Release: `mobile-debug-20261129-2` (private pre-release).

## Round 8: badge animation + update notifier (2026-11-29)
- The About badge's signals animate; a notify-only update check reads `router-page-releases` (publishing rules, incl. `--latest=false`: `updater-notes.md`). Targeted tests only; animation not yet seen on a device.

## 2026-11-29: public, one repo
- `router-page` is public and holds every release: `android-v<x.y.z>` (`RouterPage-<v>-android.apk`, never Latest) and `desktop-v<x.y.z>`.
- Android 0.1.0 is published and signed with the release key (kept outside the repo; see `docs/mobile/updater-notes.md`).
- The old test pre-releases were removed.
