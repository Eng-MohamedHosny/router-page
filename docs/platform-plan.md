# Platform, size & low-end plan (debate round 5, agreed)

Context: the user confirmed the Electron build works end to end on the HG531. Rust/Tauri is **cancelled** by the user. New requirements: (R1) much smaller downloads; (R2) Windows 7/8/8.1, 32-bit Windows, and very weak PCs (Pentium-class, ~2 GB RAM).

## Measured facts (2026-11-25, dev machine Win11 26300)
- Electron 45 x64 dist: 357 MB (`electron.exe` 239 MB, locales 48.8 MB, `dxcompiler.dll` 24.6 MB). Zips to 151 MB.
- Electron 22.3.27 ia32: zip 87 MB, dist 198 MB.
  - Node 16.17.1 TLS reaches the HG531 (TLSv1.1/AES256-SHA, 200 OK).
  - `crypto.webcrypto` and `X509Certificate` are present.
  - The renderer sandbox works.
- Renderer sandbox on this machine: Electron 22 and 40–42 OK. Electron 43–45 crash (0x80000003).
- `win32-ia32` builds exist up to Electron 43. Electron 44+ has no ia32 build (verified via the release URLs).
- `@peculiar/x509` 3.1.0 declares `engines.node ^20.19 || >=22.12`.

## Decisions

### 1. Two release channels, one codebase
| Channel | OS | Arch | Electron | Notes |
|---|---|---|---|---|
| **Modern** | Win10/11 | **x64 only** | **42.11.18** pinned; move to 46+ only when it passes the sandbox probe | Never `--no-sandbox`. CI/release sandbox-probe gate. |
| **Legacy** | Win7/8/8.1 **and any 32-bit Windows** | **ia32 only** | **22.3.27** pinned | EOL Chromium. `legacy` is internal only: users see "32-bit" (they read "Legacy" as an old version). |

Legacy channel hardening, because Chromium 108 is unpatched:
- **Block ALL public sub-resources by default** (strict LAN-only). Allow them only through a per-host opt-in toggle.
- `sandbox: true` everywhere.
- The `ui` and `router` views must run in **separate renderer processes**. Assert `toolbar.getOSProcessId() !== router.getOSProcessId()` at startup and refuse to run otherwise.

### 2. Compat adapter (Electron 22 ↔ 42)
All version differences live in one module (`src/main/compat.ts`), with no scattered version checks.
- `WebContentsView` (30+) → `BrowserView` on 22. On window close, destroy the BrowserView webContents explicitly.
- `webContents.navigationHistory` (32+) → `canGoBack/goBack/canGoForward/goForward` on 22.
- `will-navigate`/`will-redirect`: read the URL from **both** the 2nd arg and `event.url`: `(e, url) => url ?? e.url`. This is a real bug today in `security.ts`: on Electron 22, `e.url` is undefined.
- `will-frame-navigate` (25+) is absent on 22 → `will-navigate` + webRequest `subFrame` checks.
- ~~`session.registerPreloadScript` / `preload` + `nodeIntegrationInSubFrames`~~ **superseded (see implementation notes)**: router frames have NO preload; shims are injected over the DevTools protocol on both channels. Zero IPC to router frames by construction. Validate `event.senderFrame` in every IPC handler.
- `details.initiator` may be absent on 22. Don't rely on it; the Legacy public sub-resource block covers that gap.
- Node 16 runtime: no global `fetch`, no `structuredClone`, no `globalThis.crypto` → use `node:crypto` `webcrypto`. esbuild targets per channel: `node16`/`chrome108` vs `node22`/`chrome14x`.
- **`@peculiar/x509` on Node 16:** verify `CertAuthority.create()` / `leafFor()` / `signedByThisCa()` under Electron 22. If it fails, pin an older Node-16-compatible version or replace it with a minimal DER builder. Don't ignore the engines warning silently.
- Playwright `_electron` must be verified against Electron 22 early. The e2e suite runs on **both** channels.

### 3. Size
- electron-builder: asar, production deps only, `electronLanguages: ['en-US','ar']` (−47 MB). Keep `LICENSES.chromium.html` (license obligation).
- Modern: remove `dxcompiler.dll` **and** `dxil.dll` only together with disabling WebGPU (`disable-features=WebGPU` + `--disable-blink-features=WebGPU`). Verify on both GPU and SwiftShader. Keep SwiftShader.
- **Downloads:**
  - **`.zip` is the default portable download** (Win7/10 can't open `.7z` natively).
  - `.7z` is offered as "smaller download (needs 7-Zip/WinRAR)".
  - Optional NSIS LZMA solid installer (no per-launch %TEMP% extraction).
  - A single-file `portable.exe` stays secondary.
- Report the actual sizes per artifact.

### 4. Low-resource mode
Auto-enabled on Legacy, or when total RAM ≤ 4 GB:
- `--renderer-process-limit=2` minimum (**never 1**), plus the ui≠router PID assertion.
- Site-isolation trials may be disabled **only** with the ui/router process separation asserted.
- Spellchecker off, lazy DevTools.
- Legacy ia32: `--js-flags=--max-old-space-size=256`.
- `app.disableHardwareAcceleration()` in low-resource mode, to be validated on the real Win7 box (RAM and stability). SwiftShader stays available.
- RAM targets on the HG531 login page: **Legacy ia32 < 200 MB** total working set; **Modern x64 < 320 MB**.

### 5. Win7 realism
Document the prerequisites in Arabic + English with direct links: **Windows 7 SP1, KB2533623, Universal CRT (KB2999226) / VC++ 2015-2022 x86 redistributable**. Consider bundling the UCRT DLLs if a bare Win7 fails.

### 6. Self-test log (for the user's manual Win7 test)
On launch, write to a log file next to the app:
- Electron, Chromium and Node versions; OS build; arch; total RAM; channel; low-resource on/off
- whether the sandbox is active; ui PID vs router PID
- summed working set and private bytes from `app.getAppMetrics()` at +10 s
- startup ms
- the HG531 handshake rung and latency (if a router was opened)

## Implementation notes (sections 1-6 implemented; measured 2026-11-25 on the dev machine)
- **Sandbox**: works on Electron 42.11.18 and 22.3.27 here; the gate (`scripts/sandbox-gate.mjs`) passes on both and *fails* on 45.5.0 (renderer crash 0x80000003), so it detects the known breakage. `--no-sandbox` was never needed.
- **Playwright 1.65 `_electron` drives Electron 22.3.27** (ia32) fine: the full e2e suite runs on both channels, dev bundles and packaged builds.
- **`@peculiar/x509` 3.1.0 runs on Electron 22's Node 16.17** (CA create / leafFor / signedByThisCa / real handshake): no replacement needed. Proven by `smoke:legacy` under `ELECTRON_RUN_AS_NODE`.
- **Real bugs the Legacy runtime exposed**: `security.ts` read `e.url` (undefined on 22), now `compat.onNavigationAttempt`; `server.closeAllConnections()` does not exist on Node 16, the proxy now tracks its sockets; Electron 22 *exports* `WebContentsView`/`BaseWindow` but has no `win.contentView`, so the view class is chosen by version (>= 30) and not by `typeof`.
- **WebGPU switches (deviation)**: `--disable-features=WebGPU` and `--disable-blink-features=WebGPU` do nothing on Chromium 148 (`navigator.gpu.requestAdapter()` still returned an AMD adapter). `--disable-features=WebGPUService` makes it resolve to `null`. Modern passes `WebGPUService,WebGPU` + `disable-blink-features=WebGPU`; the e2e asserts the adapter is `null`.
- **Shim delivery (design change)**: a preload ran in an isolated world (page scripts would never see `window.attachEvent` & co) and once per window, not per document; it also skipped sub-frames intermittently on Electron 22 under load. Replaced on both channels by `webContents.debugger` (protocol 1.3) + `Page.addScriptToEvaluateOnNewDocument({ runImmediately: true })` with no `worldName`: main world, document start, every frame; popups via `did-create-window`; `Target.setAutoAttach` for out-of-process iframes; re-attach on `detach`. The router view has no preload and no `nodeIntegrationInSubFrames`. A contents with no renderer yet answers protocol commands only once its first navigation starts, so the injector and the first `about:blank` load run together. Chromium may reuse an initial about:blank window for a same-origin navigation, in which case the new-document script is not re-run: per-document work in shims must hook window-level events. Verified: `--repeat-each=10` on both channels 10/10, F12 DevTools still opens and the shims survive a reload.
- **Measured RAM on the HG531 login page** (packaged builds, `app.getAppMetrics()` at +12 s, median of 3, working set / private): Modern normal 427 / 241 MB, Modern low-resource (GPU off) 363 / 161 MB; Legacy normal 317 / 146 MB, Legacy low-resource (GPU off) 299 / 166 MB. The targets (< 320 MB Modern, < 200 MB Legacy) are **not** met on this machine; `--in-process-gpu` would take Legacy to about 265 MB but removes the GPU process sandbox, so it is not enabled.
- **RAM after the CDP shim change** (dev bundles on the HG531 login page, `npm run measure -- <channel>`, working set / private MB, median of 3): Modern normal 384 / 180, low-resource (GPU off) 388 / 166, low-resource + GPU on 384 / 177; Legacy normal 316 / 177, low-resource (GPU off) 307 / 175, low-resource + GPU on 354 / 213. The debugger adds no visible cost; the targets are still missed (see above). Low-resource mode saves little on this 14 GB machine; the A/B that matters is on the real Win7 box.
