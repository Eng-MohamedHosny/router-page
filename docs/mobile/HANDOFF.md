# Mobile handoff (Android) — snapshot 2026-11-28 ~23:50 Cairo (instabox machine)

Start here in a fresh chat: read `docs/ORCHESTRATION.md` and this file (and only what it points to), then continue from "Next steps". Reply to the owner in Egyptian Arabic. History lives in `docs/mobile/STATUS.md`; don't re-read it whole.

Scope: `mobile-app/` and `docs/mobile/` only. Desktop (`browser/`, desktop docs) belongs to another orchestrator; it also pushes to origin main, so `git pull --rebase` before pushing.

## Now (in flight)
- All mobile work runs on the instabox machine (Linux, repo `/data/home/Projects/router-page`). The Windows PC is off; don't resume its chats.
- Owner (asleep, 2026-11-28 ~23:15): "do everything needed, use Neon to debate when unsure; I want it all done and ready when I wake up". He approved a debug APK on a private GitHub release (by "do everything").
- **ZTE H168N short-body fix** (report `docs/reports/2026-11-28-zte-h168n-short-body.md`). Mobile debate thread on this machine (use it for follow-ups with `t3_thread_send`; the PC thread in ORCHESTRATION.md is dead):
  `thread:delegated-task:command%3Amcp%3A3a6b4f0b-c1e4-48c2-97d7-e8b05ca967a3%3Adelegate-task%3A3f675f8c-eb37-4214-b1ee-e7ce2364a4e1` → **AGREED** (round 2).
  Agreed plan: attachments keep CL + strict copy; other Length bodies (>0) re-framed to WebView as chunked; clean short EOF → terminator + short-body report; IO error → no terminator + RST (skip closeGracefully); extra bytes dropped; HEAD/304/1xx/204/CL:0 unchanged; chunked + GatedMitmRelay stay strict; empty 200 with CL>0 → bad-response via first-chunk pre-read. Diagnostics: `ProxyListener.onShortBody`, `RouterError.netError` (from `error.description` names), `DiagnosticsInfo`/`sanitizedDiagnostics` without host/IP.
  - **A MERGED** (`eca0f00`, 148/148 targeted): Neon wrote it, ran out of quota before committing; I ran the tests, committed, merged, then wired `DiagnosticsInfo.shortBody/error` in `AppController.diagnostics()` + bad-response copy (`c508167`).
  - **B (Neon, NEXT; scheduled task fires 2026-11-28 23:25 UTC when Neon's quota resets; if still out, do it myself):** one-time https fallback: `onMainFrameError` gets `request.method`; GET + http + port 80 only; active :443 probe with `TlsLadder` on IO; defer `fail()`/`onPageError` and suppress `onFinished` while probing; cancel the probe on open/close/suspendPage/loadAgain/reload; `crashRecovery.onLoadRequested`; keep sign-in armed.
  - **C MERGED** (`ed0a639`, Sonnet, 151/151, snapshots reviewed): Open https (http can't-reach/bad-response only, `AppController.openHttps`) + Copy report, normal top bar on error pages (pill edit + tabs), start hint `e.g. 192.168.1.1`. Original brief: error screen `OpenHttps` (http failures only) + `CopyReport`, keep the scheme in `RouterErrorPageState`, bad-response copy "<host> answered, but its page arrived broken"; ALSO: address pill tap on the error screen (it has its own top bar, no edit/tabs), and the start-field placeholder cut off ("Enter the IP of your router — e.g"). Update `ErrorsScreenshotTest`.

## Last done
- **P-3D polish merged** (`9eb8aec`): still picture under 3 GiB / lowRam / no WebGL, 512 px textures, splash card from frame 1, 50 ms step cap. Revyl: splash 3/3 OK, 3D drag OK. RAM before/after NOT measured (Revyl perf shows main-process RSS only). Notes `p3d-notes.md`, clip `docs/mobile/p3d/`.
- **P-UX merged** (`1293b6b`): sheets, motion, tab swipe/undo, address editing, chips (opened/found only), onboarding sign-in fields. 203/203 targeted; Revyl videos `docs/mobile/pux/`. Notes `pux-notes.md`. SignInFlowTest not run (needs emulator).
- Round 5 (see STATUS): last full gate 520/520 JVM, SignInFlowTest 11/11, AuthGateFlowTest 8/8.

## Next steps (ordered)
1. Delegate ZTE B (Neon), review, merge.
2. Gate once after all merges, what this machine can run: `testDebugUnitTest`, `lint`, `assembleRelease` (+ size). Instrumented tests, release-minified TLS test and router smoke wait for an emulator / the owner's phone.
3. Revyl check of the final debug APK (error screen + one splash), stop sessions.
4. Debug APK → GitHub release on the private repo (pre-release, tag `mobile-debug-YYYYMMDD-N`). STATUS "Round 6", refresh this file, push main.
5. For the owner's phone: ZTE router test (the real bug), RAM on the idle start page (`dumpsys meminfo`), SignInFlowTest when a PC/emulator exists.

## Open decisions for the owner
- Splash default: DF stays unless he picks D or F.
- Play Console account ($25) before January 2027 (developer verification).
- Confirm applicationId `io.github.engmohamedhosny.routerpage`.

## Gotchas learned
- This machine: JDK 21, SDK `/data/home/Android/sdk` (platform 36, build-tools 36), `ANDROID_HOME` in ~/.bashrc; each worktree needs `mobile-app/local.properties` (`sdk.dir=...`). **No /dev/kvm → no emulator.** RAM 7.8 GB: don't run two Gradle builds at once if avoidable.
- Disk on /data is small (20 GB). npm/pip/uv caches were cleared 2026-11-28 to get back to 5 GB free; delete finished worktrees' `app/build`.
- Revyl CLI `~/.revyl/bin/revyl` (logged in; free 1,200 min/month, ~14 used). Recordings are tied to the **current directory** (`.revyl/` state): always `cd` to one scratch dir for start AND stop. It creates `.revyl/` in the cwd (excluded in `.git/info/exclude`). Undo bar is 3 s: target taps are too slow, use `--x/--y`. `device back` on the start page exits the app. App on Revyl: `d60b4d3f-6c38-46c7-8912-430821ed6d9c`. Cloud devices can't reach LAN routers.
- Owner rule: all UI work → Sonnet (`claudeAgent`, `claude-sonnet-5-5`, effort high); non-UI → Neon (`antigravity`, `gemini-4-neon`, thought_level high), a NEW `delegate_task` each time, never the debate thread.
- Board numbers are exact (1 px = 1 dp); English-only strings for now.
- Keep delegated tasks small; long sub-agent threads die at the limit.

## Builds
- No APK yet with P-3D polish + P-UX + ZTE. Older: Round 5 debug APK (PC only).
