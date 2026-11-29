# Router Page: project status & working memory (2026-11-26)

Single source of truth for picking work back up. Keep it updated after each milestone.

## Product
- A free, open-source, **dedicated** browser that opens old ISP router admin pages modern browsers refuse (Egypt: TE Data/WE, Etisalat, Orange; Huawei HG531/HG532…).
- Router-first branding; technically it allows private-network devices only.
- Windows now (Modern + Legacy builds); Android later (`mobile-app/`, untouched).
- Portable `.zip` is the main download.

## Fleet / process (owner's rules)
- **Opus (me):** orchestrator, planner and reviewer.
- **Implementer:** Claude Sonnet 5.5 at **high** effort via `delegate_task` (provider `claudeAgent_2`), always in a worktree.
- **Debater:** Gemini 4 Neon at thought_level high (provider `antigravity`). Keep **ONE thread** for all debate rounds:
  - `thread:delegated-task:command%3Amcp%3A3dc42cdb-9b4a-4418-a9b0-3481fd0c0b98%3Adelegate-task%3Ab0ee3eca-ae37-49fa-bbf6-0fd9f083bb53`
  - Send follow-ups with `t3_thread_send`.
- **UI designer:** the owner's Claude Design chat (Opus), working on branch `ui/design` (worktree `H:\Side Projects\RouterPage-ui`).
- **Flow:** plan → debate with Neon until AGREED → implement → I review + run the full gate myself → merge.
- **Merge order** for parallel work: UI first, then core.
- **Owner priorities:** functionality first. Size is deprioritized until the design is final. UI must match the canvas exactly. The owner speaks Egyptian Arabic.

## Root cause (HG531 V1 @ 192.168.1.250, the only test device; the dev PC reaches it)
- `http` 307 → https.
- TLS max **1.1**, cipher AES256-SHA, no RFC5746 renegotiation_info.
- Expired self-signed cert (`mediarouter.home`).
- **Hangs silently if the ClientHello offers TLS 1.3.**
- Fix: an in-app CONNECT MITM proxy that dials upstream with Electron's Node `tls`: a TLS ladder (1.0–1.2 → 1.0 → compact → 1.2–1.3) with 3 s rungs, an ephemeral in-memory CA, pinned DNS, and private-only scope.

## Architecture (browser/)
- **Two channels:**
  - **Modern:** Electron **42.11.18** x64. 43–45 crash the renderer sandbox on the owner's Win11 Insider 26300; never `--no-sandbox`.
  - **Legacy:** Electron **22.3.27** ia32, for Win7/8 and all 32-bit Windows. Strict LAN-only: blocks all public sub-resources.
- Compat layer: `src/main/compat.ts`.
- Router IE shims are injected via CDP `Page.addScriptToEvaluateOnNewDocument` (main world). The router view has no preload and no IPC.
- **New UI (merged):** a frameless window with three ui views + router views.
  - `chrome` (94px; 130 with the banner)
  - ONE shared `page` view per window
  - `overlay`: full-window for menus/dialogs; tight 360×56 toast / 380×56 find; detached when idle
- **Contract:** `browser/src/shared/contract.ts` **v2.4** (tab drag + preview, generic sign-in reasons). `ROLE_API` is the per-view allowlist, enforced by `ipc-guard` + the mock.
- Saved passwords: `safeStorage` only, never sent to renderers.
- **Auto sign-in** (HG531 form, ZyXEL "Web-Based Configurator" SPA, HTTP 401):
  - TOFU binding: certificate over https; router **MAC** (from `arp -a`) + network over plain http.
  - Main frame only. Probes are credential-free `Runtime.evaluate`; credentials go only as `Runtime.callFunctionOn` arguments.
  - The page is probed about every 150 ms (about 2.5 s; up to 20 s for a recognised app still starting). 1 attempt per open.
  - Success is verified (a navigation for HG531, page state for SPAs) before `signedInAutomatically`.
  - A password page that no model knows gets one "not supported" toast per open.
  - Model registry: `src/main/signin/models/`. Manual tests: `docs/signin-manual-test.md`.
  - Main router 192.168.1.1 = ZyXEL VMG3625-T50B (V550ABTL0b2z): https with its own http→https script redirect.
- Docs:
  - `docs/browser-plan.md` (§11 binding)
  - `docs/platform-plan.md`
  - `docs/design-handoff/HANDOFF.md`
  - `docs/ui-build/{UI-IMPLEMENTER,FIDELITY,INTEGRATION}.md`
  - `docs/win7-test.md`
  - `docs/backlog.md`

## Commands (from browser/)
- `npm run test:modern` / `test:legacy`: typecheck + unit + smoke + sandbox gate + e2e
- `npm run hg531:modern|legacy`: read-only real-router smoke
- `npm run start:modern|legacy`: run the app
- `npm run dist:modern|legacy`: packages. Set `ROUTERPAGE_RELEASE_DIR` outside the workspace, because the asar gets locked.
- `npm run ui:preview` (http://localhost:5178) and `ui:shots`: the designer's preview and screenshots
- `npm run measure`: RAM/startup

## Current state (main @ f03f377 + merges)
- **Gate:** Modern 333 unit / 66 e2e / hg531 2/2 all pass. Legacy the same.
  - One flaky unit test in `test/unit/ui-store.test.ts` (failed once in 6 runs) is unresolved.
- **Merged so far:** M0/M1 core, the two channels, the UI design (`ui/design`), the core UI backend (`t3/e1304cc1`), and the integration plus contract v2.1 (`t3/514ce6d4`).

## Open issues / TODO (next work)
1. **The owner is testing the app now** and will report many fixes. Collect them, plan, debate if architectural, then delegate.
2. **RAM is far above target:**
   - start page: Modern 563 MB WS (3D hero), Legacy 372 MB WS in low-resource
   - targets: Modern < 320, Legacy < 200
   - Needs a dedicated optimization pass with no visual change.
3. **Electron 42 occasional cold-start hang** (seen in e2e; the harness retries once). It may be the Insider-build machine; investigate.
4. **Owner's manual sign-in tests** (`docs/signin-manual-test.md`): ZyXEL right password once and ONE wrong one; repeat the HG531 success case (credential passing changed).
   - Renderer follow-ups: the toast box cuts "…for this router yet" by 2 px (`.toast` padding 18px → 14px); show a note for the `unencrypted` flag on `SavedRouter` and the confirmSignIn request.
5. **Real Windows 7 test is pending:** see `docs/win7-test.md`. The packaged legacy zip goes to the owner's 2 GB Pentium box.
6. **Pending owner decisions:**
   - Ctrl+click: foreground tab (now) or background tab + toast (canvas)?
   - TLS badge on the error page when nothing was negotiated: hidden now (recommended)
   - find bar 8px higher than the preview: recommend leaving it
7. Image licences: the owner handles these himself. Don't raise them.
8. **Backlog** (`docs/backlog.md`):
   - auto-update (signed, portable-zip aware, per channel). Needs a design + debate.
   - Arabic UI strings (`strings.ts` is ready for it)
   - more router models for auto sign-in
   - Android app
9. Old worktrees `t3/46945428`, `t3/7f173497`, `t3/e1304cc1`, `t3/514ce6d4` are merged and can be pruned. `RouterPage-ui` is the designer's worktree.

## Round 2 (2026-11-26): owner's test feedback, merged
- Merged: ZyXEL VMG3625 auto sign-in plus a MAC anchor for plain-http routers (`t3/ca8aee4f`), page/overlay polish (`t3/76a54cb9`), and tabs drag/tear-off, zoom, print and mouse side buttons (`t3/901b6cc6`, contract v2.2).
- Gate after all merges: Modern and Legacy both pass 365 unit / 87 e2e. hg531 3/3.
- Owner to test by hand:
  - ZyXEL sign-in (`docs/signin-manual-test.md`)
  - a real print
  - zoom on the 192.168.1.1 page
- Open:
  - `http://192.168.1.250` → https shows "legacy TLS" with no version (`open/pipeline.ts`)
  - a torn-off tab's window does not follow the pointer while dragging
  - no Ctrl+1..9
  - zooming the app's own screens: owner decision
  - Electron 42 cold-start hang (the harness retries)

## Round 3 (2026-11-26): owner's feedback, on the task branch, not merged yet
- Done:
  - Windows 11 style caption glyphs (`chrome/glyphs.ts`).
  - Zoom also applies to the app's own screens (page view only; chrome and overlay stay at 100%). Screens reflow under 760px wide / 420px high.
  - A floating card while a tab is held outside its strip (`main/ui/drag-preview.ts`, `drag.html`). Contract **v2.3** (`tabs.dragPreview`). Opaque card without a GPU or before Windows 10, so Legacy always gets the opaque one. The only tab says "Move window here".
  - "Add router" on unsaved scan results (start page, onboarding step 3).
  - Themed scrollbars: `ui.css` for the app views, `main/ui/scrollbars.ts` for router pages (`insertCSS`, plus an adopted style sheet in sub-frames).
- Gate on the branch: Modern 367 unit / 95 e2e; Legacy 367 unit / 95 e2e (1 skipped, Modern only). hg531:modern 3/3.
- Not checked: a real Windows 7 PC (card fallback), real multi-DPI monitors (scale was forced), a hand drag by the owner.

## Round 3 (2026-11-26), merged
- WS4 `t3/c2b4b60c`: Win11 caption glyphs, zoom on app screens, tear-off drag preview (contract v2.3), "Add router" from scan results, themed scrollbars (app + router pages).
- WS5 `t3/fcf67ae1`: `generic-form` auto sign-in (contract v2.4). Hardened per debate:
  - skips PPPoE / Wi-Fi / change-password / logout / captcha pages;
  - only same-origin frames;
  - asks on first use and stores a fingerprint only after a verified success;
  - outcomes 'failed' / 'uncertain'; `javascript:` links count as the submit control.
  - Dev-only `ROUTERPAGE_SIGNIN_FORCE_GENERIC=1`.
- Gate: Modern and Legacy each 397 unit / 120 e2e. hg531 3/3.
- Known limit: a wrong-password page as big as the login page could read as success. Test manually.

## Round 4 (2026-11-26), merged
- Sign-in (Opus): no question on first use, since saving the password is the consent.
  - The HTTP MAC is learned on the first sign-in.
  - It asks only when the MAC/cert changes, the form changes, or the last attempt failed or was uncertain.
- WS6 `t3/d2ffd0f8`:
  - tab drop snaps or glides into its slot; "+" stays put;
  - onboarding has no per-row Add (a saved device is opened directly);
  - one router per IP: refused on save, existing duplicates merged at load with a `routers.json.before-merge` backup;
  - the dialog no longer replays its entry animation;
  - new feature icon; WebGL context-loss restore in hero3d.
- e2e harness: a failed sandbox probe now FAILS the run. `--no-sandbox` only with `ROUTERPAGE_E2E_NO_SANDBOX=1`.
- Gate: Modern 402 unit / 119 e2e (one drag test fixed afterwards: a glide race in the test). Legacy 402 / 126. hg531 3/3.
- Pending: the owner's ZyXEL sign-in log (`ROUTERPAGE_LOG`); whether the hero should sway instead of spinning fully.

## Round 5 (2026-11-26): owner's quick UI fixes, on the task branch, not merged yet
- Done:
  - Settings: no second sign-ins card under Security; cog icon; tour card in General; About has versions and the author row (contract v2.5).
  - Scan chips: soft colour clouds inside the glass, drifting on hover (static in low-resource).
  - Print (Modern): "Print…" / Ctrl+P opens a "Print preview" tab (printToPDF + Chromium's viewer; own session, no preload; temp file deleted with the tab). Legacy keeps the system dialog: Electron 22's viewer stays blank with `disable-site-isolation-trials`, which low-resource mode always sets there.
  - App icon (`browser/build/`, `npm run icon`). electron-builder now edits the exe (`signExecutable: false`), so the package is named "Router Page", not "Electron".
- Owner to check by hand: the viewer's print button and the print dialog's title (packaged build).
- Seen once more: Playwright often cannot launch a *packaged* exe here ("Process failed to launch"), with and without the exe edit. Normal launches were fine 8/8.

## Round 5 (2026-11-27), merged; shared with testers
- WS7 `t3/df3bcc54`:
  - settings dedupe, gear icon, tour in General, About with author;
  - print preview tab (Modern; Legacy keeps the native dialog);
  - glow chips; app icon `build/icon.ico`.
- Light mode is the default (`3b3c16a`).
- ZyXEL "Duplicated login" (one admin session at a time) counts as 'busy': a notice, not a failure (`682b6ab`).
- Gate: Modern and Legacy each 407 unit, Modern 127 e2e and Legacy 126 e2e. hg531 3/3.
- Portable builds: `H:\Side Projects\RouterPage-release\{modern,legacy}`, shared on Drive via the folder "Router Page – test builds".
- **Next (desktop):**
  - collect the colleagues' router feedback;
  - optional auto-logout on tab close (owner to decide);
  - hero spin vs sway (owner to decide);
  - Legacy print preview (memory trade-off);
  - RAM optimisation;
  - Electron 42 cold-start hang;
  - auto-update;
  - final portable vs installer.
- **Mobile:** not started (`mobile-app/`). Its own orchestrator thread; see docs/ORCHESTRATION.md.

## Round 6 (2026-11-28): tester feedback, ZTE ZXHN H168N, merged
- **Report:** http://192.168.1.1 never opened. The app showed "Can't reach" with `net error -354` (`ERR_CONTENT_LENGTH_MISMATCH`: the router declares a Content-Length and sends less).
- **WS8, merged** (`t3/af9479fb`, plus `89b8b01`):
  - **Lenient http-forward:** upstream Content-Length is dropped and the body re-framed. A short body is ended cleanly and noted as `short body: expected X got Y`. A cut-off `Content-Disposition: attachment` download still fails visibly.
  - **HTTPS fallback:** a broken HTTP load is retried once on HTTPS when TLS was negotiated.
  - **Error screen:** a new `bad-response` code, "answered, but its page arrived broken". An empty or garbled reply maps to `bad-upstream-response`.
  - **Error names:** reports print the name, e.g. `ERR_CONTENT_LENGTH_MISMATCH (-354)`.
- **Gate:**
  - Legacy e2e: 129/129 on the second run.
  - hg531: 3/3 on the second run.
  - Modern e2e:
    - The full run had 3 failures under machine load: a sandbox-probe timeout, the platform shims test, and a ui-window drag via `post-drag.ps1`.
    - The targeted rerun of `platform`, `ui-window` and `app-ui` passed 45/45 with the probe OK.
  - Unit counts were not captured.
- **Not verified:**
  - Not tested on a real H168N.
  - The TLS-bridge (443) path doesn't share this leniency.
- **Known issue:** `handleRequest` adds a socket listener per request on reused proxy connections (`MaxListenersExceededWarning`).

## Round 7 (2026-11-28/29): print preview, installer, shortcuts, About, Arabic, auto-update, merged
- **WS9:** a PDF.js print preview on both channels, with no site isolation. It's lazy-loaded: +0 MB idle, about +76 MB while open on Legacy.
- **WS10:** portable zip plus an NSIS `-setup.exe` per channel.
  - Modern and Legacy install side by side.
  - `installKind` shows in About and in the report.
  - The installed build keeps its profile in `%APPDATA%\RouterPage[-Legacy]`.
- **WS11:**
  - the TLS version in the http→https banner;
  - Ctrl+1..8 / Ctrl+9 / Ctrl+Shift+PgUp/PgDn;
  - the proxy per-request socket-listener leak is fixed.
- **About:**
  - the Credits card is removed;
  - an 88 px photo;
  - GitHub/LinkedIn buttons go through `app.openLink` to the fixed `AUTHOR_LINKS`.
- **WS12:** Arabic UI + RTL + Settings → Language (system / English / العربية, applied live).
  - Tahoma is the Arabic fallback font for Win7.
  - IPs and addresses stay LTR.
  - The diagnostics report stays English.
- **WS13:** a signed auto-updater (`docs/auto-update-design.md`).
  - Each channel gets only its own feed, and there are no downgrades.
  - Nothing downloads without a click.
  - NSIS installs upgrade silently and relaunch; portable builds download the file and reveal its folder.
  - It's DISABLED until the owner does the steps in `docs/auto-update.md` (`UPDATE_REPO` + `packaging/update-keys.json`).
- **Gate (Windows, 2026-11-29):**
  - typecheck clean; unit 494/494 on both channels.
  - e2e, Modern and Legacy: 2 failures each, the same 2 on both channels. Both were stale tests, fixed in `ea4e0b0`:
    - `app-ui:564` still expected the old author card and the Credits card;
    - `ui-feedback:263` read the Add router button's style mid hover-fade.
  - Rerun of `app-ui` + `ui-feedback`:
    - Legacy 30/30.
    - Modern 30/30 on the second run. The first had a one-off failure at `app-ui:245` (router menu shortcuts).
  - The Round 7 failures noted on Linux (platform shims, keyboard-tabs, owner-fixes, ui-window zoom) all passed in this full run.
  - Before this run, `npm ci` under npm 11 skipped Electron's install script. Run `node node_modules/electron/install.js` after `npm ci`.
- **Not verified:** RTL visuals in use, Arabic on a real Win7 PC, and an updater end-to-end run against a mock feed.

## Round 8 (2026-11-29): owner feedback on Round 7, merged
- **Naming** (`t3/f2a0ae01`, Claude Sonnet):
  - Users read "Legacy" as an old app, so the files are now `RouterPage-<ver>-x64-*` and `-x86-*` (portable zip + setup).
  - Shortcuts are "Router Page" and "Router Page (32-bit)". About and diagnostics show 64-bit/32-bit.
  - The internal channel id stays `legacy`.
  - The x64 NSIS installer refuses Windows older than 10 and points to the x86 build.
  - An existing "(Legacy)" install folder is moved on upgrade.
- **32-bit art animates:** router art is exempt from the low-resource animation kill (CPU ~7–20% of one core on the dev PC). The 2D twin of a 3D hero only floats; the 3D hero has no LED animation either.
- **RTL polish** (`ws12-rtl-polish`, Claude Opus):
  - Arabic placeholders are RTL while LTR inputs are empty.
  - Caption buttons are mirrored, with close at the outer left, and the RTL tab-drop/tear-off math is fixed.
  - The Cairo font is bundled (Arabic subset, OFL).
  - The footer stays on one line.
  - IP/URL runs are isolated, ellipsis sides are fixed, and the sign-in confirmation buttons wrap.
  - New `ui-rtl.e2e.ts`.
  - `rtl.shots.ts` and `SHOTS_LANG=ar` are available for screenshots.
- **Arabic copy** (Opus, `80b72b8`):
  - Natural UI Arabic instead of literal translations.
  - `arCount()` uses `Intl.PluralRules('ar')` for counted nouns.
  - `cf6461c` keeps the bidi isolates in RTL only; in English they leaked into button text.
- **Gate:**
  - Unit 498/498 on both channels.
  - The full e2e run failed the same 3 tests on both channels, all from the English isolate marks. After `cf6461c`, `app-ui`, `ui-broken-router`, `ui-owner-fixes` and `ui-rtl` pass 36/36 on both channels.
- Neon's Antigravity quota ran out on 2026-11-29 (reset ~2026-12-03). The owner chose Claude agents meanwhile.
