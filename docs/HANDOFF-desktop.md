# Desktop handoff (Router Page for Windows, `browser/`)

Snapshot for a fresh orchestrator chat. Updated 2026-11-29 (morning, Windows). Rules: `docs/ORCHESTRATION.md` (roles, gate, hard rules, handoff). Checklist: `docs/desktop-roadmap.md`. History: `docs/STATUS.md` (Round 6 is the latest; Round 7 is being written).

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
- **Overnight 2026-11-28/29 (Linux box), all merged on main, NOT gated on Windows:**
  - **WS12:** Arabic UI + RTL + Settings → Language.
    - Neon hit its quota mid-task; Opus finished it.
    - Still to check on Windows: RTL visuals (tab strip, popovers, tear-off, print preview) and the Arabic font (Tahoma) on Win7.
  - **WS13:** signed auto-updater per `docs/auto-update-design.md`.
    - The owner's steps are in `docs/auto-update.md`.
    - It's DISABLED until `UPDATE_REPO` and `packaging/update-keys.json` are set.
    - In review, Opus fixed the `app.on('login')` order: proxy auth no longer depends on the WebContents.
  - **On Linux after both merges:** typecheck OK, unit 491/494 (only `ci-guard`, as expected), and esbuild builds both channels.
  - **Linux debate thread** (reuse it): `thread:delegated-task:command%3Amcp%3Ab9a230d1-7c74-472f-9a36-dd8c7a76acc7%3Adelegate-task%3Abd56549d-3fb7-4800-89a1-7c9b231eb7f2`.
  - **Neon quota is shared with the mobile chat** and ran out twice tonight. Keep delegated tasks small and tell Neon to commit often.
- **Round 7 gate passed on Windows (2026-11-29). Round 8 (owner feedback) is merged; see STATUS Round 8:** x64/x86 naming, 32-bit art animations, RTL polish + the Cairo font, and natural Arabic copy.
  - The builds are in `H:\Side Projects\RouterPage-release\{modern,legacy}` as `RouterPage-0.1.0-x64-*` / `-x86-*`. The older `*-modern-*` / `*-legacy-*` / Nov 27 files there are stale.
  - The owner has been told what to test. Wait for his report.
  - **Neon (Antigravity) quota is out until about 2026-12-03.** The owner chose Claude agents (`claudeAgent_2`: Sonnet for mechanical work, Opus for judgment work) until then.
- **Where work continues:**
  - From 2026-11-28 night, the desktop orchestrator runs on the owner's Linux box (T3 env `instabox-remote-mo`), clone `/data/home/Projects/router-page`.
  - Windows-only steps wait for the Windows PC (H:\Side Projects\Router Page): the e2e gates, `hg531`, `dist` (NSIS/zip), RAM measurement on Windows, and Win7.
  - On Linux, do code + typecheck + unit tests + design work, and commit + push `main`. Before each new task, `git pull --rebase origin main`, because the mobile chat pushes to `main` too.

## Next steps (ordered)
1. **The owner's test report on the Round 7 builds** (print preview on Legacy, the installer, About + Updates card, the shortcuts, Arabic). Fix what he finds.
2. **Windows e2e for the updater:** a loopback mock feed on an unpackaged build (`ROUTERPAGE_TEST_MODE=1` + `ROUTERPAGE_UPDATE_TEST_FEED_URL` + `ROUTERPAGE_UPDATE_TEST_KEYS`), a silent NSIS upgrade + relaunch (`/S --updated --force-run`), and the portable reveal. Also Win7 TLS to github.com.
3. **Next Neon wave:**
   - RAM (targets: Modern < 320 MB, Legacy < 200 MB working set, now about 563/455 and 372);
   - the Electron 42 cold-start hang. Both touch `tuning.ts`, so run them as one task or one after the other. They need Windows to measure.
4. v1.0.0, a changelog and the first public release, once the owner has done the auto-update steps. Signing is optional.
5. Tester reports (roadmap A) whenever the owner brings them.
6. The real Win7 test on the owner's 2 GB Pentium (`docs/win7-test.md`), including the Legacy installer.

## Open decisions for the owner
- **Desktop 0.1.0 is RELEASED (2026-11-29):** https://github.com/Eng-MohamedHosny/router-page/releases/tag/desktop-v0.1.0, marked Latest.
  - The code repo `Eng-MohamedHosny/router-page` is now PUBLIC and the only home for code and all releases. The history was rewritten to the noreply email by the mobile chat. Repo-local `user.email` = `92038848+Eng-MohamedHosny@users.noreply.github.com`.
  - Desktop tags are `desktop-v<ver>`; Android tags are `android-v<ver>` and are always published `--latest=false`.
  - Assets: `RouterPage-<ver>-windows-{x64,x86}-{setup.exe,portable.zip}` + `latest-{modern,legacy}.json`.
  - The updater only accepts `desktop-v` tags (`verify.ts` `RELEASE_TAG_PREFIX`).
  - Signing key: `C:\Users\emoha\routerpage-signing\update-v1.key` (keyId `rp-aab6728a267e7e64`), backed up in 1Password. Get the passphrase via request_secret; don't read 1Password unasked.
  - The old test repo `router-page-releases` is to be deleted by the owner. Publish nothing there.
  - Release steps: `docs/auto-update.md`.

## Gotchas learned
- **The full e2e gate flakes under machine load:**
  - Symptoms: the sandbox-probe timeout, the `platform` shims test, and the `ui-window` drag via `post-drag.ps1`.
  - Rerun only the failed specs once: `node scripts/channel.mjs e2e <ch> -- <spec names>`.
  - Grep for `x `/`N) `/`passed`/`failed` lines, so the failed names aren't lost.
- **npm 11 `npm ci` skips Electron's install script** (no `node_modules/electron/dist`, so `ci-guard` fails and e2e can't start). Run `node node_modules/electron/install.js` after `npm ci`.
- **`dist` writes to `browser/release/<ch>`.** Copy the zip + setup.exe to `H:\Side Projects\RouterPage-release\<ch>`.
- **Background waits:** `t3_background_wait` needs the Bash background task id, not a delegate id.
- **`ui:shots`:** it rewrites ~190 tracked PNGs in `docs/ui-build/screens`. Revert them with `git checkout -- docs/ui-build/screens` unless the change is intended.
- **HTTPS short bodies:** the TLS-bridge path is still not lenient to them. WS11's analysis says to wait for a field report, then do a per-host opt-in.
- **Linux box toolchain (checked 2026-11-28):** `cd browser && ELECTRON_SKIP_BINARY_DOWNLOAD=1 npm ci`, then `npm run typecheck` (clean) and `npx vitest run <files>` work. All unit tests pass except `ci-guard.test.ts` (3 tests), which needs the Electron binary. That's expected on Linux, so ignore it here.
- **The desktop Neon debate thread** (id in ORCHESTRATION) lives on the Windows PC's T3 and is unreachable from the Linux box. Start ONE new debate thread here when the next debate begins, and record its id in this file.
- **Auto-logout:** dropped by the owner. It only works for known models, so don't re-propose it.
