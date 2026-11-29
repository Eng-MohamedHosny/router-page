# Router Page browser

Electron + TypeScript. Design: [`../docs/browser-plan.md`](../docs/browser-plan.md); platform / size / low-end plan:
[`../docs/platform-plan.md`](../docs/platform-plan.md). Manual Windows 7 test steps: [`../docs/win7-test.md`](../docs/win7-test.md).

## Two release channels, one codebase

| Channel | For | Arch | Electron (pinned exactly) |
|---|---|---|---|
| **Modern** | Windows 10 / 11 (64-bit) | x64 | 42.11.18 |
| **Legacy** | Windows 7 / 8 / 8.1 **and every 32-bit Windows** | ia32 | 22.3.27 (end-of-life Chromium 108: hardened, see below) |

* `channels/channels.json` is the single source of truth for the pins, arch and esbuild targets.
* The Modern runtime is the root `electron` devDependency. The Legacy runtime lives in its own tiny manifest,
  `channels/legacy/package.json`, so both can be installed side by side. Everything else (the app code, `@peculiar/x509`, ...) is
  bundled by esbuild into `dist/<channel>/` and ships **no** runtime `node_modules`.
* All Electron 22 <-> 42 differences live in `src/main/compat.ts` (BrowserView vs WebContentsView, navigation history,
  `will-navigate` URL argument, no `will-frame-navigate`). The code is built with
  `node24`/`chrome140` (Modern) or `node16`/`chrome108` (Legacy).

```
npm ci                       # root deps + the Modern Electron package
npm run install:modern       # downloads the Modern Electron binary   (npm 11 blocks install scripts, so this is explicit)
npm run install:legacy       # npm ci in channels/legacy for ia32 + downloads the Legacy binary

npm run build:modern | build:legacy       # typecheck + bundle to dist/<channel>/
npm run start:modern | start:legacy       # build + run
npm run test:modern  | test:legacy        # typecheck + unit + channel smoke + sandbox gate + e2e
npm run dist:modern  | dist:legacy        # build + sandbox gate + electron-builder -> release/<channel>/ (portable .zip + NSIS -setup.exe) + size report
```

### Distribution: portable `.zip` and Windows installer (`-setup.exe`)

Each `dist:<channel>` run produces two artifacts in `release/<channel>/` (or `$ROUTERPAGE_RELEASE_DIR/<channel>/`):

* `RouterPage-<version>-<x64|x86>-portable.zip` — unzip anywhere and run `RouterPage.exe`. Profile/userData stays self-contained in `<exeDir>\RouterPageData\` (falling back to `%APPDATA%` only if the folder is read-only), and `RouterPage-selftest.log` is written next to the exe.
* `RouterPage-<version>-<x64|x86>-setup.exe` — assisted NSIS installer (per-user by default, choose install folder, Start Menu + optional Desktop shortcut, uninstaller). Writes `<installDir>\resources\install-kind` (`installed`), so the app always stores profile/userData and `selftest.log` under `%APPDATA%` (`%APPDATA%\RouterPage` for Modern, `%APPDATA%\RouterPage-Legacy` for Legacy) and never clashes with a portable copy or the other channel.

`x64` is the Modern channel and `x86` the Legacy one. **Users never see the word "Legacy"** (they read it as "an old version of the app"): the product, shortcut, install folder and uninstall names are `Router Page` and `Router Page (32-bit)`, and About shows `64-bit` / `32-bit`. `legacy` stays the internal channel id (code, scripts, update feed, `%APPDATA%\RouterPage-Legacy`, settings), so existing installs keep working. The x64 installer refuses Windows older than 10 and names the x86 installer; upgrading a 32-bit install made as "Router Page (Legacy)" moves it to the new folder.

Modern (`org.routerpage.browser`, x64) and Legacy (`org.routerpage.browser.legacy`, ia32 / Windows 7 SP1+) use distinct `appId`, install directories, shortcuts, uninstall keys and `%APPDATA%` folders, so both can be installed side by side. The runtime `installKind` (`portable` | `installed`) is shown in **Settings → About**, **Connection diagnostics** (e.g. `0.1.0 · 64-bit · installed`) and **Copy report** (e.g. `0.1.0 · 32-bit (legacy channel) · installed`).

Individual steps (`<c>` = `modern` or `legacy`): `unit:<c>` (Vitest on the system Node; the CI guard probes that channel's Electron),
`smoke:<c>` (CA + TLS ladder + proxy under that channel's own runtime via `ELECTRON_RUN_AS_NODE`, i.e. Node 24 / Node 16),
`gate:<c>` (sandbox gate), `e2e:<c>` (Playwright `_electron` against the mock router), `hg531:<c>` (opt-in real device).
`npm test` / `npm run test:e2e` / `npm run test:hg531` remain as shortcuts (Modern).
To test a packaged build instead of `dist/<channel>`: `ROUTERPAGE_PACKAGED_EXE=<path to RouterPage.exe>`.
`npm run measure -- <channel> --packaged` prints working set / private bytes on the HG531 login page (see `scripts/measure.mjs`);
add `--start` to measure the app's own start page and startup times instead (no router is contacted).
`shots:<c>` writes screenshots of the real app to `docs/ui-build/screens/app/` (see `docs/ui-build/INTEGRATION.md`).

**Sandbox gate** (`scripts/sandbox-gate.mjs`, run by `dist:*`): starts the channel's Electron with a sandboxed window and
fails if the renderer crashes or is not really sandboxed. (Electron 43-45 crashed every sandboxed renderer on the dev machine,
which is why Modern is pinned to 42.) The app never uses `--no-sandbox`.

### Legacy channel hardening

Chromium 108 is unpatched, so on the Legacy channel: **every public sub-resource is blocked** unless the user opted that host in
(strict LAN-only, in the webRequest policy *and* as a proxy backstop); `sandbox: true` everywhere; router frames get **zero IPC**
(the router view has **no preload at all**: the IE shims are injected over the DevTools protocol into the page's main world, see `src/main/shim-injector.ts`; every IPC handler validates `event.senderFrame`); and the app refuses to start if the
toolbar and the router page ever share a renderer process.

### Low-resource mode

The UI drops blur and the background blobs; the router pictures keep their animations. Automatic on the Legacy channel or when
total RAM <= 4 GiB: `renderer-process-limit=2` (never 1), site-isolation trials off (only
because the ui != router process split is asserted), spellchecker off, hardware acceleration off, and on Legacy
`--js-flags=--max-old-space-size=256`. Override: `--low-resource[=on|off|auto]` / `ROUTERPAGE_LOW_RESOURCE=1|0|auto`. Hardware acceleration
is a **separate** switch for A/B testing: `--hwaccel=on|off|auto` / `ROUTERPAGE_HWACCEL=1|0|auto` (the packaged builds include
`RouterPage-GPU-ON.bat` / `RouterPage-GPU-OFF.bat`). Command line wins over the environment.

### Self-test log

Every launch writes `RouterPage-selftest.log` next to the app (falls back to the userData folder when that is not writable):
versions, OS, RAM, channel, low-resource / GPU decisions, sandbox, ui and router renderer PIDs, startup time, summed working set +
private bytes at +10 s, and the router handshake (rung, TLS version, ms). No URLs, cookies or credentials; private IPv4 hosts are
masked to `192.168.1.x`.

## Layout

| Path | What |
|---|---|
| `channels/` | `channels.json` (pins) and `legacy/package.json` (the Legacy Electron runtime) |
| `scripts/` | `channel.mjs` (CLI behind the npm scripts), `sandbox-gate.mjs`, `measure.mjs`, `size-report.mjs`, `after-pack.cjs` |
| `electron-builder.config.cjs`, `packaging/` | packaging (asar, `en-US` + `ar` locales only, portable `.zip` + assisted NSIS `-setup.exe`), `installer.nsh`, GPU A/B launchers |
| `src/main/compat.ts` | every Electron 22 <-> 42 difference |
| `src/main/channel.ts`, `tuning.ts`, `process-separation.ts`, `ipc-guard.ts`, `selftest.ts` | channel policy, low-resource + switches, ui != router assertion, IPC sender check, self-test log |
| `src/main/proxy/` | in-process proxy: auth, scope, CONNECT peek + TLS MITM, forward proxy, public tunnel |
| `src/main/tls-ladder.ts` | upstream TLS rungs 1-4, per-(ip,port) cache |
| `src/main/ca.ts` | ephemeral in-memory CA + leaf minting |
| `src/main/scope-policy.ts` | resolve-once scope classification |
| `src/main/net-policy.ts` | request / navigation decisions (pure) |
| `src/main/security.ts` | sessions, proxy config, login, cert verify proc, webRequest, navigation policy |
| `src/main/shell.ts` | window + minimal toolbar + diagnostics readout |
| `src/preload/` | toolbar bridge only (the router view has no preload) |
| `src/shims/`, `src/main/shim-injector.ts` | IE shims (plain script, main world) and the DevTools-protocol injector (`Page.addScriptToEvaluateOnNewDocument`) |
| `test/mock-router/` | legacy-router fixtures (system Node/OpenSSL, TLS 1.0 needs `@SECLEVEL=0`) |
| `test/unit`, `test/channel-smoke`, `test/e2e`, `test/hg531` | tests |

## Environment variables

| Variable | Effect |
|---|---|
| `ROUTERPAGE_TEST_MODE=1` | loopback counts as private scope (mock router). **Never set in production.** |
| `ROUTERPAGE_TEST_HOOKS=1` | exposes `globalThis.__rp` for Playwright and the shim probe (implied by test mode); relaxes nothing |
| `ROUTERPAGE_TEST_AUTH=user:pass` | answers HTTP 401 prompts (test mode only) |
| `ROUTERPAGE_USER_DATA=dir` | overrides the userData directory |
| `ROUTERPAGE_PORTABLE=1` | applies the portable userData rule when unpackaged |
| `ROUTERPAGE_INSTALL_KIND=portable\|installed` | overrides `installKind` when unpackaged (dev/tests); packaged builds read `resources/install-kind` |
| `ROUTERPAGE_LOG=file` | append-only debug log (Electron GUI processes don't print to a piped stdout) |
| `ROUTERPAGE_LOW_RESOURCE=1\|0\|auto` | low-resource mode (also `--low-resource[=...]`) |
| `ROUTERPAGE_HWACCEL=1\|0\|auto` | hardware acceleration (also `--hwaccel=...`) |
| `ROUTERPAGE_SELFTEST_LOG=file` | self-test log location; `ROUTERPAGE_SELFTEST_DELAY_MS` moves the memory sample (default 10000) |
| `ROUTERPAGE_CHANNEL=modern\|legacy` | which channel the tests and `test/helpers` use (default `modern`) |
| `ROUTERPAGE_PACKAGED_EXE=path` | e2e / hg531 tests drive a packaged build |
| `HG531_HOST` | real-device smoke test target (default `192.168.1.250`) |
| `ROUTERPAGE_E2E_NO_SANDBOX=1` | force `--no-sandbox` in the e2e harness (auto-detected otherwise) |

## Notes

* The e2e harness runs the sandbox probe against the channel's stock Electron. In restricted environments (e.g. agent shells in a job
  object) the sandbox cannot start and every navigation fails with `ERR_FAILED`; the harness then runs the **tests** with `--no-sandbox`
  and prints it. The shipped app never passes it. (On the dev machine the sandbox works on both channels, so it is not used.)
* Do not call `app.enableSandbox()` in the app: with `--no-sandbox` it segfaults the main process.
  Every view already sets `sandbox: true`.
* Electron-based editors/tools (T3 Code, VS Code...) open `.asar` archives they find in a watched folder and keep them locked, so a second
  `dist:*` into the same `release/<channel>/` can fail with `EBUSY ... app.asar`. Build outside the workspace: `ROUTERPAGE_RELEASE_DIR=C:	empp-release npm run dist:legacy`.
* `hg531` only loads the login page and issues the challenge `GET`; it never logs in or submits forms.
* `@peculiar/x509` 3.1.0 declares `engines.node ^20.19 || >=22.12`, but it runs correctly on Electron 22's Node 16.17
  (proved by `smoke:legacy`); the engines warning is expected and harmless.
* npm 11 blocks dependency install scripts and Electron >= 42 has no postinstall: always use `npm run install:<channel>` for the binary.
  Electron 22's installer (`extract-zip` 2) silently leaves a half-extracted `dist/` on Node >= 24; `scripts/channel.mjs` detects that
  and extracts the cached zip with Windows' own `tar.exe`.

---

## Windows 7 / 8 / 8.1 و Windows 32-bit (نسخة 32 بت) — المتطلبات

> **Router Page (32-bit)** هي النسخة المخصصة لويندوز 7 / 8 / 8.1 ولأي ويندوز **32-bit**. تعتمد على Chromium 108 (قديم ولم يعد يتلقى تحديثات أمان)،
> لذلك تفتح **صفحات الراوتر على الشبكة المحلية فقط** وتمنع أي موارد خارجية (CDN وغيرها) افتراضياً. لا تستخدمها لتصفح الإنترنت.

قبل التشغيل على ويندوز 7 لازم يكون الجهاز عليه:

1. **Windows 7 Service Pack 1** — [KB976932](https://support.microsoft.com/kb/976932) ([كتالوج مايكروسوفت](https://www.catalog.update.microsoft.com/Search.aspx?q=KB976932)).
2. **التحديث KB2533623** (تحميل مكتبات النظام بأمان) — [الشرح](https://support.microsoft.com/help/2533623) · [التحميل](https://www.catalog.update.microsoft.com/Search.aspx?q=KB2533623).
3. **Universal C Runtime (KB2999226)** — [الشرح](https://support.microsoft.com/help/2999226) · [التحميل](https://www.catalog.update.microsoft.com/Search.aspx?q=KB2999226)
   (أو حزمة **Microsoft Visual C++ 2015-2022 Redistributable (x86)**: <https://aka.ms/vs/17/release/vc_redist.x86.exe> إن قبلت التثبيت على جهازك).
4. معالج يدعم **SSE3** (أي معالج من بعد Pentium 4 Prescott / Core 2 تقريباً) و **2 جيجا رام** على الأقل.

الاستخدام: ثبّت البرنامج باستخدام `RouterPage-…-x86-setup.exe`، أو فك الضغط عن النسخة المحمولة `RouterPage-…-x86-portable.zip` في أي مجلد (مثلاً سطح المكتب) وشغّل `RouterPage.exe`.
ملف `RouterPage-selftest.log` بيتكتب جنب البرنامج (أو داخل `%APPDATA%\RouterPage-Legacy` للنسخة المثبّتة) — ابعته لو في مشكلة. خطوات الاختبار الكاملة في [`../docs/win7-test.md`](../docs/win7-test.md).

## Windows 7 / 8 / 8.1 and 32-bit Windows (the 32-bit build): prerequisites

> **Router Page (32-bit)** targets Windows 7 / 8 / 8.1 and **any 32-bit Windows**. It is built on Chromium 108, which no longer receives
> security fixes, so it only opens **router pages on the local network** and blocks every public sub-resource (CDNs etc.) by default.
> Do not use it to browse the internet.

Before running on Windows 7 the PC needs:

1. **Windows 7 Service Pack 1**: [KB976932](https://support.microsoft.com/kb/976932) ([Microsoft Update Catalog](https://www.catalog.update.microsoft.com/Search.aspx?q=KB976932)).
2. **Update KB2533623** (secure library loading): [description](https://support.microsoft.com/help/2533623) · [download](https://www.catalog.update.microsoft.com/Search.aspx?q=KB2533623).
3. **Universal C Runtime (KB2999226)**: [description](https://support.microsoft.com/help/2999226) · [download](https://www.catalog.update.microsoft.com/Search.aspx?q=KB2999226)
   (or the **Microsoft Visual C++ 2015-2022 Redistributable (x86)**: <https://aka.ms/vs/17/release/vc_redist.x86.exe>, if it installs on that PC).
4. A CPU with **SSE3** (anything from about Pentium 4 Prescott / Core 2 on) and at least **2 GB RAM**.

Usage: run the installer `RouterPage-…-x86-setup.exe`, or unzip the portable `RouterPage-…-x86-portable.zip` anywhere and run `RouterPage.exe`. A self-test log is written next to the portable exe (or in `%APPDATA%\RouterPage-Legacy\selftest.log` when installed): send it back with any bug report. Full test steps: [`../docs/win7-test.md`](../docs/win7-test.md).
