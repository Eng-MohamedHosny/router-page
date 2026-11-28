# Mobile handoff (Android) — snapshot 2026-11-28 ~21:40 Cairo

Start here in a fresh chat: read `docs/ORCHESTRATION.md` and this file (and only what it points to), then continue from "Next steps". Reply to the owner in Egyptian Arabic. History lives in `docs/mobile/STATUS.md`; don't re-read it whole.

Scope: `mobile-app/` and `docs/mobile/` only. Desktop (`browser/`, desktop docs) belongs to another orchestrator in the same checkout.

## Now (in flight)
- **Running (owner OK'd the plan 2026-11-28 ~21:45):**
  - P-3D finish (Sonnet, new worktree, merges `t3/ab74dc9c`): `thread:delegated-task:command%3Amcp%3A65a0cbf1-127f-405e-b2e2-b0cc57857420%3Adelegate-task%3A1d7955ff-e8bc-4a30-8691-1ef1bd7eed8e`
  - ZTE plan debate sent to the mobile Neon debate thread; delegate the fix to Neon after AGREED.
  - P-UX finish starts after P-3D merges.
- The previous mobile chat (~790k tokens) and its two Sonnet sub-agents died at the 5-hour limit. **Do not resume** them (cache-miss cost):
  - old orchestrator `thread:mcp:9329bfce-9bef-4f2d-9065-a2b9af4f3e7c:390ca6b2-e400-469d-b629-4f1d54c42d0f:1`
  - P-3D `thread:delegated-task:command%3Amcp%3A7e9ac1aa-37b6-4085-985b-5d86ca2dbe37%3Adelegate-task%3Ad8038c36-257f-42ca-abad-986a187ad9cc`
  - P-UX `thread:delegated-task:command%3Amcp%3A7e9ac1aa-37b6-4085-985b-5d86ca2dbe37%3Adelegate-task%3A5101a207-0f8d-48a4-ba29-fa3b203df0fb`
- Unmerged branches (both worktrees are clean; all work is committed):
  - **P-3D** `t3/ab74dc9c` (worktree `F:/DevCaches/.t3/worktrees/Router Page/t3-ab74dc9c-…`): final commit `052a69e` + main merge `e9c8cd4` (main up to `faea7f5`). 71 files. Router3DView (three.js glb in a locked-down WebView, single instance handed between screens, stills on low-RAM/no-WebGL), splash D/F/DF 2.3–2.4 s landing in the start hero, diagnostics label wrap, Windows-app router icons. **Left:** RAM measurement main vs branch (idle start page, app + WebView renderer), final report; I haven't reviewed the diff.
  - **P-UX** `t3/75fb9488`: one WIP commit `09ea3b4` (main up to `d793b34`). 41 files, all 7 items implemented (sheets, motion, tab swipe/undo, address editing, suggestions, onboarding fields); compiles, targeted tests + snapshots OK. **Left:** emulator screen recordings on rp-api36, `SignInFlowTest`, final gate + release build.
  - Overlap between them: `ui/screens/start/StartScreen.kt` + `start_{light,dark}.png` snapshots. Merge P-3D first, then P-UX rebases/merges main and resolves.
- Owner has NOT yet approved the next round; wait for his OK before delegating.

## Last done
- Round 5 (see STATUS): M2-wire merged (`517e5d0`), AuthGate (`71b2a4c`), session consolidation (`0b89148`), router-switch wipe fix + §18 tests (`bec92a4`). Last mobile gate on main: 520/520 JVM, SignInFlowTest 11/11, AuthGateFlowTest 8/8.
- Owner tested the debug APK on his phone: auto sign-in works on his real router.

## Next steps (ordered, after the owner's OK)
1. **Finish P-3D** (new small Sonnet task in the existing worktree `t3/ab74dc9c`): merge current main, RAM check (main vs branch, one run each), targeted tests, short report. I review + merge.
2. **Finish P-UX** (new small Sonnet task in `t3/75fb9488`): merge main (after P-3D lands; resolve StartScreen), recordings on rp-api36, SignInFlowTest once, release build. Squash the WIP into a real commit. I review recordings + merge.
   - One emulator at a time (PC RAM). Tasks 1 and 2 must not run the emulator concurrently — tell each one.
3. **ZTE H168N short body fix** (Neon, non-UI; report `docs/reports/2026-11-28-zte-h168n-short-body.md`). Can run in parallel with 1–2 (no file overlap: `proxy/`, `downloads/`, `web/RouterError.kt`, tests). Debate the plan with Neon in the mobile debate thread first (small). Plan:
   - `ForwardHandler.relayResponse`: when the response has a body (not HEAD/1xx/204/304), don't forward the router's `Content-Length`; relay `Length` framing close-delimited (we already send `Connection: close`). HEAD/304 keep the described length.
   - `HttpFraming`: a lenient `copyUpTo(count)` that stops at EOF and returns the bytes copied; never relays bytes past the declared length. Chunked stays strict.
   - Short body → finish cleanly, log `short body: expected X got Y` to diagnostics/copy report.
   - Strict exceptions: `Content-Disposition: attachment` cut off → fail visibly (abort the socket, never complete); a 200 that declared a body but sent 0 bytes → typed `bad-response` error instead of a blank page.
   - `RouterDownloader`: confirm a short `Length` body still fails (never saved as complete).
   - Check whether the MITM (https) path reuses ForwardHandler; if yes it gets the same leniency, if not note it (desktop left it strict).
   - Error screen: `bad-response` = "<host> answered, but its page arrived broken" with Try again / Open https / Copy report (no power/same-network/scan steps). Reports print `ERR_CONTENT_LENGTH_MISMATCH (-354)` style names. (UI copy change is tiny; Neon may touch ErrorScreen strings only, or hand it to Sonnet.)
   - One-time https fallback: if the http load fails with bad-response/-354 and the router's 443 negotiated TLS (Prober/ladder), retry once on https.
   - JVM fake-router tests on 127.0.0.1: (a) CL 1000 + 200 bytes + close → page OK, short-body logged; (b) more bytes than declared → extra discarded; (c) normal chunked + fixed-length → byte-identical; (d) HEAD and 304 → no body, length kept; (e) cut-off attachment → fails; (f) empty 200 with CL>0 → bad-response.
4. Revyl cloud check (owner asked, 2026-11-28): after P-3D/P-UX merge, upload the debug APK and record splash / onboarding / start 3D drag / tab swipe+undo / sheets on a cloud Android emulator (`revyl device ...`); look at the videos myself before the owner gets the APK. Check `revyl billing status` first.
5. Full mobile gate once after the merges; new debug APK for the owner; STATUS "Round 6"; refresh this file; push main.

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
