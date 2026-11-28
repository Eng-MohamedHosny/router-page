# Desktop handoff (Router Page for Windows, `browser/`)

Snapshot for a fresh orchestrator chat. Updated 2026-11-28 (late). Rules: `docs/ORCHESTRATION.md` (roles, gate, hard rules, handoff). Checklist: `docs/desktop-roadmap.md`. History: `docs/STATUS.md` (Round 6 is the latest; Round 7 is being written).

## Scope
- **Mine:** `browser/` and `docs/`, except `docs/mobile/`.
- **Mobile:** another orchestrator owns `mobile-app/` and `docs/mobile/`, in the same checkout: "Router Page: Mobile (Android) app – Chat 2", `mcp:3c8efd41-dba2-4596-9067-5135db85d5a5`. Never touch, reformat or commit its paths.
- **Owner:** reply in Egyptian Arabic. The owner follows from a phone, so keep updates short, with "test this" steps.
- **Implementer:** the owner chose Neon for desktop work: `delegate_task`, provider `antigravity`, model `gemini-4-neon`, options `{thought_level: "high"}`, `isolation: "worktree"`.
  - Give each brief the rules preamble: read ORCHESTRATION + this file, `browser/` only, the test budget, a Co-Authored-By line for Gemini 4 Neon, and a report-back format.
  - Neon shells inherit `ELECTRON_RUN_AS_NODE=1` from T3, so tell it to unset that before e2e.

## Now (in flight)
- **Round 7 is merged on `main`:**
  - **WS11:** TLS version in the http→https banner; Ctrl+1..8 / Ctrl+9 / Ctrl+Shift+PgUp/PgDn; proxy listener leak fixed.
  - **WS9:** a PDF.js print preview on both channels, with no site isolation. It's lazy-loaded: +0 MB idle, about +76 MB while open on Legacy.
  - **WS10:** portable zip plus an NSIS `-setup.exe` per channel. Modern and Legacy install side by side, `installKind` shows in About and in the report, and the installed build keeps its profile in `%APPDATA%\RouterPage[-Legacy]`.
  - **About page (mine):** the Credits card is removed, the photo is 88 px, and GitHub/LinkedIn buttons use `app.openLink` with fixed URLs in `main/ui/manager.ts` `AUTHOR_LINKS`.
    - The LinkedIn URL `linkedin.com/in/eng-mohamedhosny` was confirmed by the owner.
- **Overnight 2026-11-28 (Linux box, owner asleep, asked to finish everything possible):**
  - The new desktop debate thread on Linux is `thread:delegated-task:command%3Amcp%3Ab9a230d1-7c74-472f-9a36-dd8c7a76acc7%3Adelegate-task%3Abd56549d-3fb7-4800-89a1-7c9b231eb7f2`. Auto-update design AGREED, see `docs/auto-update-design.md`. Reuse this thread for future desktop debates.
  - **WS12 is MERGED on main:** Arabic UI + RTL + Settings → Language (System/English/العربية).
    - Neon hit its quota mid-task; Opus finished the CSS, tests and review.
    - On Linux: typecheck OK, unit 454/457 (only `ci-guard` fails, as expected), and esbuild builds both channels.
    - Still needs a Windows visual check of RTL (chrome tab strip, popovers, tear-off, print preview, the Arabic font on Win7) and the e2e gate (e2e selectors may depend on English text).
  - **WS13 (auto-update) is RUNNING** with Neon in a worktree, per `docs/auto-update-design.md`: `thread:delegated-task:command%3Amcp%3A69c6b5d2-390a-41e1-86f6-f3e9b9a15aef%3Adelegate-task%3A87f0fc48-93c6-44ca-b89a-f464aa11c71e`. If Neon's quota cuts it off, finish from the worktree (it was told to commit often).
- **Full gate after the Round 7 merges is NOT done** (state 2026-11-28 22:55 Cairo):
  - The first run was cut by a T3 restart. Modern got 82 passed / 7 failed before it stopped. 2 of the failures were sandbox-probe timeouts while the mobile Gradle builds were loading the PC. The causes of the other 5 are unknown: app-ui:564 help/tour, platform:84 shims, ui-feedback:263 scan results, ui-owner-fixes:155 tab hold, ui-signin-zyxel:89, ui-signin:60 wrong password, ui-window:69 zoom.
  - **Rerun of those Modern specs: 48 passed, 2 failed.** The failures were a sandbox-probe timeout (load) and `platform.e2e.ts:84` (the shims test).
    - The shims test also failed under load in Round 6, then passed in isolation. Check whether it's flaky or real on the next Windows session.
  - **Legacy full: 112 passed, 4 failed, 1 skipped (first run, not rerun):**
    - `app-ui:564` (Help → welcome tour);
    - `ui-feedback:116` (zoom menu / new window zoomed);
    - `ui-keyboard-tabs:143` (unmodified digits / PageUp reach the page). This one is WS11's new spec. It passed in Neon's own run, so check it first.
    - `ui-owner-fixes:74` (tab release overlap).
  - **hg531: 3/3 passed.**
  - **Next Windows session:**
    - rerun these 4 Legacy specs plus Modern `platform.e2e` once;
    - fix the real failures, then build.
    - These can be investigated on Linux by reading the code and specs, but e2e can't run there.
  - Legacy `ui-window.e2e.ts:529` (tear-off) failed once in WS9's own run.
  - **No new builds exist for Round 7. Don't tell the owner to test Round 7 until the gate passes on Windows.**
- **Where work continues:**
  - From 2026-11-28 night, the desktop orchestrator runs on the owner's Linux box (T3 env `instabox-remote-mo`), clone `/data/home/Projects/router-page`.
  - Windows-only steps wait for the Windows PC (H:\Side Projects\Router Page): the e2e gates, `hg531`, `dist` (NSIS/zip), RAM measurement on Windows, and Win7.
  - On Linux, do code + typecheck + unit tests + design work, and commit + push `main`. Before each new task, `git pull --rebase origin main`, because the mobile chat pushes to `main` too.

## Next steps (ordered)
1. On the next Windows session: run the full gate once (rerun failed specs once only) and fix real failures. Then write Round 7 in STATUS, push, and `dist` both channels to `H:\Side Projects\RouterPage-release`. Then tell the owner what to test: print preview on Legacy, the installer, About, the shortcuts.
2. **Next Neon wave:**
   - RAM (targets: Modern < 320 MB, Legacy < 200 MB working set, now about 563/455 and 372);
   - the Electron 42 cold-start hang. Both touch `tuning.ts`, so run them as one task or one after the other.
3. **Auto-update:** design first. GitHub Releases feed, per channel, portable-aware (use `installKind`), signed. Debate it in the desktop Neon thread (ORCHESTRATION lists the id).
4. Arabic UI (`strings.ts`), then v1.0.0, a changelog and a release page. Signing is optional.
5. Tester reports (roadmap A) whenever the owner brings them.
6. The real Win7 test on the owner's 2 GB Pentium (`docs/win7-test.md`), including the Legacy installer.

## Open decisions for the owner
- None right now.

## Gotchas learned
- **The full e2e gate flakes under machine load:**
  - Symptoms: the sandbox-probe timeout, the `platform` shims test, and the `ui-window` drag via `post-drag.ps1`.
  - Rerun only the failed specs once: `node scripts/channel.mjs e2e <ch> -- <spec names>`.
  - Grep for `x `/`N) `/`passed`/`failed` lines, so the failed names aren't lost.
- **Background waits:** `t3_background_wait` needs the Bash background task id, not a delegate id.
- **`ui:shots`:** it rewrites ~190 tracked PNGs in `docs/ui-build/screens`. Revert them with `git checkout -- docs/ui-build/screens` unless the change is intended.
- **HTTPS short bodies:** the TLS-bridge path is still not lenient to them. WS11's analysis says to wait for a field report, then do a per-host opt-in.
- **Linux box toolchain (checked 2026-11-28):** `cd browser && ELECTRON_SKIP_BINARY_DOWNLOAD=1 npm ci`, then `npm run typecheck` (clean) and `npx vitest run <files>` work. All unit tests pass except `ci-guard.test.ts` (3 tests), which needs the Electron binary. That's expected on Linux, so ignore it here.
- **The desktop Neon debate thread** (id in ORCHESTRATION) lives on the Windows PC's T3 and is unreachable from the Linux box. Start ONE new debate thread here when the next debate begins, and record its id in this file.
- **Auto-logout:** dropped by the owner. It only works for known models, so don't re-propose it.
