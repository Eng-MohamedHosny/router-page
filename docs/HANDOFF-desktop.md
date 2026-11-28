# Desktop handoff (Router Page for Windows, `browser/`)

Snapshot for a fresh orchestrator chat. Updated 2026-11-28. Rules: `docs/ORCHESTRATION.md` (roles, gate, hard rules, handoff). Checklist: `docs/desktop-roadmap.md`. History: `docs/STATUS.md` (Round 6 is the latest).

## Scope
- **Mine:** `browser/` and `docs/`, except `docs/mobile/`.
- **Mobile:** another orchestrator thread owns `mobile-app/` and `docs/mobile/`, in the same checkout. Never touch, reformat or commit its paths.
- **Owner:** reply in Egyptian Arabic. The owner follows from a phone, so keep updates short, with "test this" steps.

## Now (in flight)
- **Running:** nothing.
- **Remote:** none yet. A private GitHub repo was proposed so work can continue from a server; waiting for the owner's OK before creating or pushing.
- **Mobile report:** `docs/reports/2026-11-28-zte-h168n-short-body.md`, for the owner to hand to the mobile thread. Android has the same short-body bug in `proxy/ForwardHandler.kt` + `HttpFraming.copyExactly`.

## Last done
- **Round 6 / WS8:** ZTE ZXHN H168N `net error -354` (`ERR_CONTENT_LENGTH_MISMATCH`).
  - The fix is merged and **confirmed by the tester on the real router**: the page opens and auto sign-in works.
  - What changed:
    - lenient http-forward that re-frames the body and ends short bodies cleanly;
    - a cut-off attachment download still fails;
    - a one-time HTTPS fallback;
    - a new `bad-response` error screen;
    - net-error names in reports.
- **Builds from main `faea7f5`, 2026-11-28:**
  - `H:\Side Projects\RouterPage-release\modern\modern\RouterPage-0.1.0-modern-x64.zip`
  - `...\legacy\legacy\RouterPage-0.1.0-legacy-ia32.zip`
  - The nested folders exist because `ROUTERPAGE_RELEASE_DIR` already gets `<channel>` appended. Next time set it to `H:\Side Projects\RouterPage-release` only.

## Next steps (ordered)
1. Collect more tester reports (roadmap A): model, ISP, opened?, sign-in?, Copy report, `selftest.log`.
2. **Owner decisions (roadmap B):**
   - auto-logout on close for single-session routers;
   - 3D hero spin vs sway;
   - Legacy print preview (costs RAM);
   - portable vs installer vs both.
3. **Quality (roadmap C):**
   - RAM targets: Modern < 320 MB, Legacy < 200 MB;
   - Electron 42 cold-start hang;
   - real Win7 test (`docs/win7-test.md`);
   - the TLS version missing in the http→https banner;
   - Ctrl+1..9.
4. **Release (roadmap D):**
   - auto-update (design + Neon debate, GitHub Releases);
   - Arabic UI;
   - v1.0.0 + changelog;
   - optional signing.

## Open decisions for the owner
- The 4 in roadmap B.
- The private GitHub repo: name, and whether to push all history (`.git` is ~140 MB).

## Gotchas learned
- The full e2e gate flakes under machine load:
  - Symptoms: the sandbox-probe timeout, the `platform` shims test, and the `ui-window` drag via `post-drag.ps1`.
  - Rerun only the failed specs once with `node scripts/channel.mjs e2e modern -- <spec names>`.
  - Pipe through grep that keeps `x `/`failed`/`passed` lines, so the failed test names aren't lost.
- `t3_background_wait` needs the Bash background task id, not a delegate id.
- Known small issue: `handleRequest` adds a socket listener per request on reused proxy connections (`MaxListenersExceededWarning`).
- The HTTPS (TLS-bridge) path is not lenient to short bodies yet.
