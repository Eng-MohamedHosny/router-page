# M2 Screens Part B Notes (Android)

Stateless Jetpack Compose screens implementing boards **M2 (Onboarding)**, **M8 (Errors)**, **M9 (Sheets)**, **M10 (Settings & About)**, and **M11 (Dialogs & Empty States)** (plus the HTTP 401 sign-in dialog from M7 `Loading.dc.html`), matched 1:1 to the `.dc.html` source numbers (360×800 dp canvas, 1 px = 1 dp, font px = sp).

Light mode uses Sky light (English rows); dark mode uses Graphite dark (Arabic rows' colours, surfaces, borders, and dark frosted buttons applied to the English LTR layouts). All layouts are RTL-safe using start/end semantics and mirrored directional icons.

---

## Screens & Immutable State Classes

### 1. M2 Onboarding (`ui/screens/onboarding/OnboardingScreen.kt`)
- **Composable:** `OnboardingScreen(state, onSkip, onBack, onNext, onAllowLocalNetwork, onSelectRouter, onManualIpChange, onRouterNameChange, onSelectIcon, onRememberSignInChange)`
- **State:** `OnboardingUiState`, `OnboardingStep` (`Welcome`, `WhyBrowserSaysNo`, `LocalNetworkPermission`, `FindRouter`, `SaveRouter`, `Done`), `DiscoveredRouterOption`
- Covers all 6 steps including the local-network permission explanation step, Chrome vs. Router Page comparison, discovered router radio list + manual IP input, router name + 5-icon strip + Remember sign-in toggle, and Done step.

### 2. M8 Errors (`ui/screens/errors/ErrorScreen.kt`)
- **Composable:** `RouterErrorScreen(state, onBack, onMenuClick, onPrimaryAction, onSecondaryAction, onTipAction)`
- **State:** `RouterErrorPageState`, `ErrorPageVariant`, `ErrorTipAction`, `ErrorPrimaryAction`, `ErrorSecondaryAction`
- **Proxy error mapping:** `RouterErrorPageState.fromProxyError(errorCode, address, routerName, ...)` maps every proxy code from `web/RouterError.kt` plus platform codes:
  - `"unreachable"`, `"timeout"`, `"dns"` → `CantReach` (board screen A, with `"Scan network"` tip button)
  - `"no-lan-network"` → `WifiOff` (board screen B, with `"Wi-Fi settings"` tip button)
  - `"vpn-lockdown"` → `VpnBlocking` (board screen C)
  - `"local-network-denied"` → `LocalNetworkPermissionDenied` (board screen D, with `"Allow"` tip button and `"Open settings"` primary button)
  - `"webview-too-old"` → `WebViewTooOld` (board screen E, with `"Update"` primary button)
  - `"out-of-scope"` → `OutOfScope`
  - `"tls-handshake"` → `TlsHandshake`
  - `"pin-mismatch"` → `CertificateChanged`
  - `"bad-response"` → `BadResponse`
  - Unknown codes fall back to `CantReach` carrying `RouterError.fromProxyCode(code)?.explanation`.

### 3. M9 Sheets (`ui/screens/sheets/SheetsScreens.kt`)
- **Composables:**
  - `BrowserMenuSheet(state, onAction, onZoomOut, onZoomIn, onSelectTheme)` — ⋮ bottom sheet with 3 quick tiles (New tab, My routers, Add a router), Zoom stepper, 3-swatch Theme row (Graphite / Midnight / Violet), and the 7 menu items with group dividers.
  - `DiagnosticsSheet(state, onCopyDiagnostics)` — Connection diagnostics bottom sheet with key-value list (TLS version, Cipher, Certificate, Shims, Ladder rung, Network, Gateway) and `"Copy diagnostics"`.
  - `FindOnPageBar(state, onQueryChange, onPreviousMatch, onNextMatch, onClose)` — 56dp top search bar with match count (`"1 of 4"`), previous/next chevrons, and close button.
- **State:** `BrowserMenuSheetState`, `BrowserMenuAction`, `DiagnosticsSheetState`, `DiagnosticsRow`, `DiagnosticsValueTone`, `FindOnPageBarState`.

### 4. M10 Settings & About (`ui/screens/settings/SettingsScreens.kt`)
- **Composables:**
  - `SettingsScreen(state, onBack, onSelectSection)` — single-column Settings overview.
  - `AppearanceSettingsScreen(state, onBack, onSelectMode, onSelectTheme, onSelectHero)` — Light/Dark/System segmented control, 3 theme swatch tiles (`Sky · Graphite`, `Sky · Midnight`, `Violet`), and 3×2 start-page router hero picker with `3D` badge.
  - `SecuritySettingsScreen(state, onBack, onAllowLegacyTlsChange, onAcceptOldCertificatesChange, onAskBeforeSavedSignInChange, onBlockPublicAddressesChange, onForgetSignIn)` — 4 security toggle rows + Saved sign-ins list with `"Forget"` action.
  - `AboutScreen(state, onBack, onLinkClick)` — app icon tile, version/WebView line, tagline, and 4 action links.
- **State:** `SettingsOverviewState`, `SettingsSection`, `AppearanceSettingsState`, `SecuritySettingsState`, `SavedSignInItem`, `AboutScreenState`, `AboutLinkAction`.

### 5. M11 Dialogs & Empty States (`ui/screens/dialogs/DialogsScreens.kt`)
- **Composables:**
  - `ExternalLinkDialog(state, onCancel, onOpenInBrowser)` — public-link warning dialog.
  - `SaveFileDialog(state, onCancel, onSave)` + `FileSavedToast(onOpenFile, message)` — file save confirmation dialog and bottom toast with `"Open"` action.
  - `RouterPopupSheet(state, onClose, content)` — full-height pop-up window sheet with header + arbitrary content slot for the popup `RouterWebView`.
  - `HttpAuthDialog(state, onUsernameChange, onPasswordChange, onRememberChange, onCancel, onSignIn)` — HTTP 401 username/password dialog with `"Remember for this router"` switch (from `Loading.dc.html`).
  - `EmptyStateScreen(state, onPrimaryClick, onSecondaryClick, onBack, onMenuClick)` — both empty states (`NoRoutersSaved`, `ScanFoundNothing`).
- **State:** `ExternalLinkDialogState`, `SaveFileDialogState`, `RouterPopupSheetState`, `HttpAuthDialogState`, `EmptyStateUiState`, `EmptyStateVariant`.

---

## Shared Pieces in `ui/screens/common/` (Candidates for Promotion)

Because `ui/components/**` and `ui/theme/**` were read-only in this round, shared board-faithful primitives live in `ui/screens/common/` and can be promoted into `ui/components/` and `ui/theme/` after M2 merges:

- **`BoardTokens.kt`** — `BoardColors` (`rememberBoardColors()`) adding board tokens not yet in `RpPalette` (`btnBg`/`btnFg`/`btnBorder` dark frosted buttons, `chipStrong`, `pillBg`/`pillLine`/`pillShadow`, `quickBg`/`quickFg`/`quickIcon`/`quickBorder`, `tabCount*`, `dialogSolid`, `dangerBg`/`dangerBorder`) plus `RouterArtId` enum mapping `res/drawable-nodpi/b_router_*.webp`.
- **`BoardIcons.kt`** — exact SVG path `ImageVector`s extracted 1:1 from the 5 `.dc.html` boards (preserving exact stroke widths `1.8`–`3.0` and `autoMirror` for directional icons).
- **`BoardPrimitives.kt`** — `BoardGlassCanvas` (exact 380dp/340dp ambient blob positions), `BoardPrimaryButton`, `BoardSecondaryButton`, `BoardSwitch` (48×28dp and compact 44×26dp), `BoardRouterTopBar`, `Modifier.sheetTopBorder`, `BoardHeroGlow`, and `MockRouterPageBackdrop` (for previews/snapshots).

### Resources
- Strings: `mobile-app/app/src/main/res/values/strings_screens_b.xml` (English only).
- Images: 8 WebPs copied from `docs/mobile/design-handoff/assets/` into `mobile-app/app/src/main/res/drawable-nodpi/b_router_*.webp` (to be deduped with part A by the orchestrator).

---

## Screenshot Audit & Remaining Differences

All 56 Roborazzi snapshots (`mobile-app/app/src/test/snapshots/`, 360×800dp xhdpi, Light + Dark) were inspected against the `.dc.html` source:

### Fixed during visual review
- Eliminated a subtle outer color anti-aliasing fringe on the `34dp` error status badge circle (`ErrorScreen`) and dual theme swatch circles (`BrowserMenuSheet`, `AppearanceSettingsScreen`) by nesting `background(borderColor) -> padding -> clip -> background(fillColor)`.
- Replaced 4-sided borders on `BrowserMenuSheet`, `DiagnosticsSheet`, and `RouterPopupSheet` with `Modifier.sheetTopBorder(...)` so only the top rounded edge is stroked (`border-top: 1px solid glassLine`), matching the boards.
- Switched `DialogBackdropFrame` in screenshot tests to `BoardGlassCanvas` so the translucent top bar receives the same `blobB` tint as `Dialogs.dc.html`.

### Remaining platform differences
1. **CSS `backdrop-filter: blur(...)` on translucent surfaces & scrims:** Compose's `GlassSurface` uses `RenderEffect.createBlurEffect` on its own backing layer (API 31+, solid `dialog` fallback on API < 31 / low-RAM) and cannot real-time Gaussian-blur arbitrary siblings behind a bottom sheet scrim (`backdrop-filter: blur(3px)` in `Sheets.dc.html` / `Dialogs.dc.html`). Because `palette.dialog` is `97%`/`98%` opaque, high-contrast router page text directly behind a sheet can show very faintly through the 2–3% translucency without the CSS backdrop blur.
2. **CSS `filter: blur(70px / 80px)` on ambient blobs:** `BoardGlassCanvas` reproduces the exact blob positions and soft spread via multi-stop radial gradients (identical across API 24–36 without offscreen GPU blur cost; hidden on low-RAM devices).
3. **3D hero router in Onboarding (`glb:rezus`):** Rendered as the pre-rendered static frame `b_router_rezus.webp` (per `HANDOFF.md` — turntable frames arrive when wired).
4. **CSS multi-layer drop shadows (`0 30px 60px ...` / `0 40px 90px ...`):** Approximated with Android `Modifier.shadow` ambient/spot colors where opaque; frosted `GlassSurface` cards omit native shadow to avoid dark bleed behind 5%-alpha dark glass (same rule as `m2-foundation-notes.md`).
5. **Unused `credits` string in `Settings.dc.html`:** `Settings.dc.html` defines `s.credits` in `renderVals()` but does not render it in the markup; `AboutScreen` follows the rendered markup 1:1.
