# Mobile handoff (Android) — snapshot 2026-11-29 round 7 (instabox machine)

Start here in a fresh chat: read `docs/ORCHESTRATION.md` and this file (and only what it points to), then continue from "Next steps". Reply to the owner in Egyptian Arabic. History lives in `docs/mobile/STATUS.md`; don't re-read it whole.

Scope: `mobile-app/` and `docs/mobile/` only. Desktop (`browser/`, desktop docs) belongs to another orchestrator; it also pushes to origin main, so `git pull --rebase` before pushing.

## Now (in flight)
- Nothing running. Round 7 released: https://github.com/Eng-MohamedHosny/router-page/releases/tag/mobile-debug-20261129-2 (small 3.8 MB + debug; same key as round 6).
- Waiting for the owner: which router icons he wants first / as default (all 24 are in; ask him to name them).
- All mobile work runs on the instabox machine (Linux, repo `/data/home/Projects/router-page`). The Windows PC is off; don't resume its chats.
- Mobile debate thread (Neon) on this machine: `thread:delegated-task:command%3Amcp%3A3a6b4f0b-c1e4-48c2-97d7-e8b05ca967a3%3Adelegate-task%3A3f675f8c-eb37-4214-b1ee-e7ce2364a4e1` (follow-ups via `t3_thread_send`; the PC thread in ORCHESTRATION.md is dead).

## Last done (Round 6, see STATUS)
- P-3D polish (`9eb8aec`), P-UX (`1293b6b`), ZTE A (`eca0f00`) + diagnostics wiring (`c508167`), C error UI (`ed0a639`), B https fallback (`b4c18d6`), lint fix (`0368c81`).
- Gate here: 597/597 JVM, lint OK, release 3.55 MB. Revyl final check OK.
- Debug APK released: https://github.com/Eng-MohamedHosny/router-page/releases/tag/mobile-debug-20261129-1 (pre-release, private repo). Signed with the shared key now in `mobile-app/signing/debug.keystore`.

## Next steps (ordered)
1. Owner's phone feedback on the APK: the ZTE H168N (page loads; if not, Copy report → look at "Short body"/"Error" rows), splash, tabs/undo, address edit, onboarding sign-in.
2. On a phone or a machine with an emulator: SignInFlowTest + AuthGateFlowTest, release-minified TLS test, router smoke; idle start-page RAM (`dumpsys meminfo`) vs 216.6 MB before polish.
3. ZTE B is unit-tested only: confirm on the real ZTE that the https fallback + sign-in work (sign-in policy may treat the https origin differently from the saved http one).
4. Full licence texts (Apache 2.0, MIT, OFL, CC BY) in the Licences page before any public release.
5. Desktop art effects not ported (float/shadow/hover); tabs have no per-router picture.

## Open decisions for the owner
- Splash default: DF stays unless he picks D or F.
- Play Console account ($25) before January 2027 (developer verification).
- Confirm applicationId `io.github.engmohamedhosny.routerpage`.

## Gotchas learned
- This machine: JDK 21, SDK `/data/home/Android/sdk` (platform 36, build-tools 36), `ANDROID_HOME` in ~/.bashrc; each worktree needs `mobile-app/local.properties` (`sdk.dir=...`). **No /dev/kvm → no emulator.** RAM 7.8 GB: don't run two Gradle builds at once if avoidable.
- Neon (antigravity) twice ended its turn while its Gradle run was still going, then hit quota: always check its worktree for uncommitted work and compile errors before trusting its report.
- Disk on /data is small (20 GB). npm/pip/uv caches were cleared 2026-11-28 to get back to 5 GB free; delete finished worktrees' `app/build`.
- Revyl CLI `~/.revyl/bin/revyl` (logged in; free 1,200 min/month, ~14 used). Recordings are tied to the **current directory** (`.revyl/` state): always `cd` to one scratch dir for start AND stop. It creates `.revyl/` in the cwd (excluded in `.git/info/exclude`). Undo bar is 3 s: target taps are too slow, use `--x/--y`. `device back` on the start page exits the app. App on Revyl: `d60b4d3f-6c38-46c7-8912-430821ed6d9c`. Cloud devices can't reach LAN routers.
- Owner rule: all UI work → Sonnet (`claudeAgent`, `claude-sonnet-5-5`, effort high); non-UI → Neon (`antigravity`, `gemini-4-neon`, thought_level high), a NEW `delegate_task` each time, never the debate thread.
- Board numbers are exact (1 px = 1 dp); English-only strings for now.
- Keep delegated tasks small; long sub-agent threads die at the limit.

## Builds
- Debug APK (main `0368c81`, 18.6 MB): GitHub pre-release `mobile-debug-20261129-1`; local `mobile-app/app/build/outputs/apk/debug/app-debug.apk`.
- Release APK (same commit): 3,551,035 B, local only.
