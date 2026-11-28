# Desktop handoff (Router Page for Windows, `browser/`)

Snapshot for a fresh orchestrator chat. Updated 2026-11-28. Rules: `docs/ORCHESTRATION.md` (roles, gate, hard rules, handoff). Checklist: `docs/desktop-roadmap.md`. History: `docs/STATUS.md` (Round 6 is the latest).

## Scope
- **Mine:** `browser/` and `docs/`, except `docs/mobile/`.
- **Mobile:** another orchestrator thread owns `mobile-app/` and `docs/mobile/`, in the same checkout. Never touch, reformat or commit its paths.
- **Owner:** reply in Egyptian Arabic. The owner follows from a phone, so keep updates short, with "test this" steps.

## Now (in flight)
- **Running:** 3 Neon implementers launched 2026-11-28. The owner chose Neon (`antigravity` / `gemini-4-neon`, thought_level high, worktree) as implementer for the remaining work. Shared brief: the scratchpad `preamble.md` (rules + test budget).
  - **WS9 Legacy print preview:** printToPDF + a bundled PDF renderer, no site isolation. Thread `thread:delegated-task:command%3Amcp%3A87f6c9d7-7cfb-4108-b19d-6bc9014359d6%3Adelegate-task%3Ac03b7bce-03b4-417c-9024-c6f2945f21d6`
  - **WS10 installer + portable per channel**, plus `installKind` at runtime: `...%3Adelegate-task%3A7ec00a68-263f-41fc-8093-c7dfdb7dd986`
  - **WS11:** TLS version in the banner, Ctrl+1..9 / tab reorder keys, the proxy listener leak, a TLS-bridge short-body analysis: `...%3Adelegate-task%3Af79f0aac-3b4d-4381-869c-eaa8900768a4`
  - **Merge order** when they finish: WS11, WS10, WS9. Then the full gate once, Round 7 in STATUS, push `main`.
  - **Next wave:** RAM + Electron 42 cold-start hang (after WS9, both touch `tuning.ts`). Then auto-update (needs a design), then Arabic UI.
- **Owner decisions 2026-11-28:**
  - both portable and installer;
  - add the Legacy print preview;
  - keep the 3D hero spin as it is.
  - Auto-logout: the owner didn't understand the question, so I re-explained it; waiting for the answer.
- **Remote:** private `https://github.com/Eng-MohamedHosny/router-page`; push `main` after each handoff update. The owner has another machine linked in T3 Code: open a thread there only when he says so.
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
- Auto-logout on close (roadmap B, first item), re-explained 2026-11-28.


## Gotchas learned
- The full e2e gate flakes under machine load:
  - Symptoms: the sandbox-probe timeout, the `platform` shims test, and the `ui-window` drag via `post-drag.ps1`.
  - Rerun only the failed specs once with `node scripts/channel.mjs e2e modern -- <spec names>`.
  - Pipe through grep that keeps `x `/`failed`/`passed` lines, so the failed test names aren't lost.
- `t3_background_wait` needs the Bash background task id, not a delegate id.
- Known small issue: `handleRequest` adds a socket listener per request on reused proxy connections (`MaxListenersExceededWarning`).
- The HTTPS (TLS-bridge) path is not lenient to short bodies yet.
