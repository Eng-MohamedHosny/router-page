# Mobile handoff (Android) — snapshot 2026-11-28 ~23:00

Start here in a fresh chat: read `docs/ORCHESTRATION.md` and this file (and only what it points to), then continue from "Next steps". Reply to the owner in Egyptian Arabic. History lives in `docs/mobile/STATUS.md`; don't re-read it whole.

Scope: `mobile-app/` and `docs/mobile/` only. Desktop (`browser/`, desktop docs) belongs to another orchestrator in the same checkout.

## Now (in flight) — MOVED TO THE INSTABOX MACHINE (2026-11-28 ~23:00)
- The owner shut down the Windows dev PC. All mobile work continues on the remote T3 machine (`instabox-remote-mo`, Linux, repo at `/data/home/Projects/router-page`, cloned from GitHub).
- The two Sonnet tasks on the old PC were stopped mid-work and their WIP was pushed as branches (exception to "push main only", owner's instruction so the work can move):
  - `wip/mobile-pux-finish` — P-UX merged onto main (`t3/75fb9488` + P-3D), StartScreen resolved. Left: re-record legit snapshots, build, targeted tests, recordings, SignInFlowTest once, `docs/mobile/pux-notes.md`, real commit message.
  - `wip/mobile-p3d-polish` — still image when totalMem < 3 GiB / lowRam / no WebGL (+ debug force switch + unit test), RAM trim, splash blank gap + deterministic router-in-card/flight phase. Partially done (uncommitted edits in Router3DEngine/View, pace.js, SplashScreen were committed as WIP). Left: finish, re-measure RAM, verify splash 3x.
  - Read each WIP commit message for the agent's own "where I am".
- ZTE plan: NEW mobile debate thread on this machine: `thread:delegated-task:command%3Amcp%3A3a6b4f0b-c1e4-48c2-97d7-e8b05ca967a3%3Adelegate-task%3A3f675f8c-eb37-4214-b1ee-e7ce2364a4e1` (send follow-ups there with `t3_thread_send`; the PC thread in ORCHESTRATION.md is dead). Round 1: NOT AGREED, 4 objections, all accepted: close-delimited + closeGracefully turns resets into clean 200s -> attachments keep CL strict, other Length bodies re-framed as chunked, IO error = no terminator + RST; diagnostics plumbing (ProxyListener.onShortBody, RouterError.netError, DiagnosticsInfo); https fallback must actively probe :443 via TlsLadder, GET-only, defer the error; ErrorScreen OpenHttps/CopyReport + keep scheme. Split: Neon A (framing+diagnostics) -> Neon B (https fallback) -> Sonnet C (error screen). Waiting for AGREED.
- Toolchain here: JDK 21, SDK at `/data/home/Android/sdk` (platform 36, build-tools 36, platform-tools; `ANDROID_HOME` in ~/.bashrc; worktrees need `mobile-app/local.properties` `sdk.dir=`). **No /dev/kvm -> no emulator**: UI/animation checks on Revyl, JVM/Roborazzi locally. Revyl CLI `~/.revyl/bin/revyl` already logged in; 3 stray PC sessions stopped 2026-11-28. Disk tight (~5 GB free on /data).
- WIP worktrees: `../rp-wt/p3d` (branch `mobile/p3d-polish`), `../rp-wt/pux` (`mobile/pux-finish`, tip 3e1160f). Diffs reviewed by me: OK. Next UI nit: start-page IP placeholder cut off ("Enter the IP of your rout"), on main too.
- Do **not** resume the old mobile chats (cache-miss cost).

## Last done
- **P-3D merged** (`8804e83`, branch `t3/dfdf4572`): 3D router WebView (lockdown reviewed: JS only, no file/content/network, 403 for all but its assets, deny permissions), splash D/F/DF rework, diagnostics wrap, router icons. Notes `docs/mobile/p3d-notes.md`. Idle start RAM: 84.8 → 216.6 MB PSS (+132; polish task addresses it). Release APK 2.79 → 3.52 MB. Targeted 153/153; full gate not yet run.
- Round 5 (see STATUS): last full gate 520/520 JVM, SignInFlowTest 11/11, AuthGateFlowTest 8/8. Owner's phone: auto sign-in works on his real router.

## Next steps (ordered)
1. Review + merge P-UX and P-3D polish when they report (overlap: none by brief; watch `start_*.png`).
2. ZTE fix via Neon once AGREED.
   **ZTE plan detail** (Neon, non-UI; report `docs/reports/2026-11-28-zte-h168n-short-body.md`). Can run in parallel with 1–2 (no file overlap: `proxy/`, `downloads/`, `web/RouterError.kt`, tests). Debate the plan with Neon in the mobile debate thread first (small). Plan:
   - `ForwardHandler.relayResponse`: when the response has a body (not HEAD/1xx/204/304), don't forward the router's `Content-Length`; relay `Length` framing close-delimited (we already send `Connection: close`). HEAD/304 keep the described length.
   - `HttpFraming`: a lenient `copyUpTo(count)` that stops at EOF and returns the bytes copied; never relays bytes past the declared length. Chunked stays strict.
   - Short body → finish cleanly, log `short body: expected X got Y` to diagnostics/copy report.
   - Strict exceptions: `Content-Disposition: attachment` cut off → fail visibly (abort the socket, never complete); a 200 that declared a body but sent 0 bytes → typed `bad-response` error instead of a blank page.
   - `RouterDownloader`: confirm a short `Length` body still fails (never saved as complete).
   - Check whether the MITM (https) path reuses ForwardHandler; if yes it gets the same leniency, if not note it (desktop left it strict).
   - Error screen: `bad-response` = "<host> answered, but its page arrived broken" with Try again / Open https / Copy report (no power/same-network/scan steps). Reports print `ERR_CONTENT_LENGTH_MISMATCH (-354)` style names. (UI copy change is tiny; Neon may touch ErrorScreen strings only, or hand it to Sonnet.)
   - One-time https fallback: if the http load fails with bad-response/-354 and the router's 443 negotiated TLS (Prober/ladder), retry once on https.
   - JVM fake-router tests on 127.0.0.1: (a) CL 1000 + 200 bytes + close → page OK, short-body logged; (b) more bytes than declared → extra discarded; (c) normal chunked + fixed-length → byte-identical; (d) HEAD and 304 → no body, length kept; (e) cut-off attachment → fails; (f) empty 200 with CL>0 → bad-response.
3. Revyl cloud check (owner asked, 2026-11-28): after P-3D/P-UX merge, upload the debug APK and record splash / onboarding / start 3D drag / tab swipe+undo / sheets on a cloud Android emulator (`revyl device ...`); look at the videos myself before the owner gets the APK. Check `revyl billing status` first.
4. Full mobile gate once after the merges; new debug APK for the owner; STATUS "Round 6"; refresh this file; push main.

## Open decisions for the owner
- Splash default: DF stays unless he picks D or F after the P-3D build.
- Play Console account ($25) before January 2027 (developer verification).
- Confirm applicationId `io.github.engmohamedhosny.routerpage`.

## Gotchas learned
- Only one emulator at a time (PC < 3 GB free RAM). AVDs in `F:\DevCaches\rp-avd` (`rp-api24`, `rp-api36`). Two sub-agents waited on each other for the emulator last round — serialize emulator use explicitly in briefs.
- Headless emulator: system ANR dialogs + sleeping screen broke UI tests; the harness now wakes/dismisses (keep it).
- API 24 stock WebView is 53; tests use WebView 113 installed in `rp-api24`.
- Owner rule: all UI work → Sonnet; non-UI → Neon. Neon is a NEW `delegate_task` each time, never the debate thread.
- Board numbers are exact (1 px = 1 dp); Arabic rows in the boards = dark-mode style reference only; English-only strings for now.
- Sub-agent worktrees show as `C:\Users\emoha\.t3\worktrees\…` in T3 and `F:/DevCaches/.t3/worktrees/…` in git; same checkout.
- Revyl CLI (`~/.revyl/bin/revyl.exe`, free plan, 1,200 min/month) only for UI/crash flows on the wired app; cloud devices can't reach LAN routers.
- Keep delegated tasks small; long sub-agent threads die at the limit and can't be cheaply resumed.

## Builds
- Debug APK (main, Round 5): `mobile-app/app/build/outputs/apk/debug/app-debug.apk` (2026-11-28 13:52, 18 MB).
- Release APK (main): `mobile-app/app/build/outputs/apk/release/app-release.apk` (2026-11-28 12:38, 2.79 MB).
- No APK yet with P-3D / P-UX / ZTE fix.
