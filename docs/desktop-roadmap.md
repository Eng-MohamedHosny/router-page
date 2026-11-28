# Desktop (Windows): done, and the road to the final release (v1.0)

The single checklist for the desktop orchestrator. Tick items here as they land; history lives in STATUS.md.

## Done (merged on main, full gate green: Modern and Legacy 407 unit / ~127 e2e, hg531 3/3)

**Core**
- In-app TLS proxy (TLS ladder 1.0–1.3, ephemeral CA, pinned DNS, private-network-only scope).
- IE shims over CDP.
- Two channels:
  - Modern: Electron 42, x64.
  - Legacy: Electron 22, ia32, Win7+, strict LAN-only.
- Low-resource mode.
- Sandbox always on.

**UI**
- Matches the Claude Design canvas: frameless window, tabs, start page with a 3D/2D hero, My routers, onboarding, settings, overlay menus and dialogs, toasts, the find bar, and diagnostics.
- Three themes, with light as the default.
- Themed scrollbars, Win11 caption glyphs, and the app icon.

**Browser features**
- Zoom on router pages and app screens.
- Print: preview tab on Modern, native dialog on Legacy.
- Mouse back/forward side buttons.
- Tabs: hover, reorder, tear-off to a new window with a drag preview card, and merge back.
- Home logo button.

**Routers**
- Network scan ("Find my router", "Scan again", "Add router" from results).
- One router per IP: duplicates are refused, old ones merged with a backup.
- Onboarding flow fixed.
- Vendor labels.

**Auto sign-in**
- Models: HG531, ZyXEL VMG3625 SPA, HTTP 401, and a generic form model (hardened per the Neon debate).
- TOFU certificate binding, MAC anchor for http, and no question on first use.
- Outcomes: failed, uncertain, and busy (a single-session router).
- Credentials passed via `callFunctionOn` args.
- `ROUTERPAGE_SIGNIN_FORCE_GENERIC` is dev-only.

**About**
- Author ("Created by Eng. Mohamed Hosny") with avatar, plus version, Electron, Chromium and channel.

**Builds**
- Portable zip/7z for both channels in `H:\Side Projects\RouterPage-release`, shared with testers on Drive ("Router Page – test builds").

## Remaining to reach the final release

### A. Tester feedback (top priority, starts when the owner brings it)
- [ ] Collect colleagues' reports: router model, ISP, page opened?, auto sign-in?, `selftest.log`.
- [ ] Fix per-router issues. Add sign-in models for common Egyptian ISP routers if the generic one fails on them (e.g. ZTE H108N/H188A, Huawei HG630/HG8245/DG8045, TP-Link VN020).
  - [x] **ZTE ZXHN H168N** (tester, 2026-11-28): http://192.168.1.1 never opens, wrong "Can't reach" screen, `net error -354` (ERR_CONTENT_LENGTH_MISMATCH, short body). Fix merged (WS8, Round 6): lenient http-forward, https fallback, "page arrived broken" screen. **Confirmed by the tester on the real router: page opens, auto sign-in works.** Report for mobile: `docs/reports/2026-11-28-zte-h168n-short-body.md`.

### B. Owner decisions still open (ask, don't assume)
- [ ] Auto-logout on tab/app close for single-session routers such as ZyXEL (avoids "already in use"). The owner asked what this means; explained 2026-11-28, waiting for the answer.
- [x] 3D hero: **keep the current full spin** (owner, 2026-11-28).
- [x] Legacy print preview: **add it** (owner, 2026-11-28), but without turning site isolation back on. In progress: WS9 (Neon).
- [x] Final distribution: **both portable zip and installer**, per channel (owner, 2026-11-28). In progress: WS10 (Neon).

### C. Quality and performance before release
- [ ] RAM optimisation, with no visual change. Targets: Modern < 320 MB working set, Legacy < 200 MB on the start page. Now about 563/455 Modern and 372 Legacy.
- [ ] Electron 42 occasional cold-start hang (the e2e harness retries). Investigate.
- [ ] Real Windows 7 test on the owner's 2 GB Pentium box (`docs/win7-test.md`).
- [ ] `http://192.168.1.250` → https banner shows "legacy TLS" without the version (`open/pipeline.ts`). In progress: WS11 (Neon).
- [ ] Nice-to-have: Ctrl+1..9 tab switching; keyboard tab reorder. In progress: WS11 (Neon).

### D. Release engineering
- [ ] Auto-update, signed and portable-aware, per channel. Needs a design and a Neon debate first; GitHub Releases is the likely feed.
- [ ] Arabic UI strings (`strings.ts` is ready for it).
- [ ] Version 1.0.0, a changelog, and a release page (GitHub Releases recommended).
- [ ] Optional code-signing certificate, to reduce SmartScreen warnings.

## Definition of "final"
1. All of A for the routers the testers reported.
2. B decided.
3. C done: the RAM targets met or the owner accepts the numbers, and Win7 verified.
4. Auto-update and the chosen distribution format shipped as v1.0.0.
