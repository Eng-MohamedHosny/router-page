# M2 Design Foundation Notes (Android)

Implements the shared Jetpack Compose theme, typography, 2px-stroke icon set, core glass components, and Roborazzi screenshot regression suite matching the final desktop canvas boards (`Final`, `Onboarding`, `Routers`, `Flow`, `Loading`) and `docs/mobile/design-brief.md`.

## Theme & Typography (`ui/theme/`)

- **`RouterPageTheme.kt`** (`RouterPageTheme`, `ThemeMode`, `ThemeOption`, `LocalRpPalette`, `LocalRpThemeIsDark`, `LocalRpLowRam`, `LocalRpShapes`):
  - Default theme is `SkyTheme` (Sky light `#EDF3F9` / accent `#0A7CC2`; Graphite dark `#0F1115` / accent `#5CC6FF`), with `MidnightTheme` and `VioletTheme` selectable via `ThemeOption`.
  - Supports `ThemeMode.Light`, `ThemeMode.Dark`, and `ThemeMode.System`.
  - Exposes the full 33-token `RpPalette` from generated `Tokens.kt` via `LocalRpPalette` (`RouterPageTheme.palette`) and maps a full Material 3 `ColorScheme` from it.
  - Detects `ActivityManager.isLowRamDevice` automatically (with `isLowRamOverride` for previews and tests) so glass surfaces and ambient blobs switch to the solid `dialog` fallback on low-RAM Android Go phones.
  - RTL-safe: inherits platform `LocalLayoutDirection` and avoids hardcoded left/right alignment.
- **`Type.kt`**:
  - Bundles static OFL **Plus Jakarta Sans** TTFs (`400`, `500`, `600`, `700`, `800`) in `app/src/main/res/font/plus_jakarta_sans_{regular,medium,semibold,bold,extrabold}.ttf`.
  - Maps the same weights per role as desktop (`HANDOFF.md` §2): 800 (`-0.03em`/`-0.02em`) for page/section headings, 700 for tile titles/buttons/uppercase labels/badges, 400–600 for body/chips/URLs, scaled for a 360dp phone viewport.
- **`Shapes.kt`**:
  - Carries desktop corner radii (`mainCard = 28dp`, `tile = 22dp`, `dialog = 26dp`, `button = 13dp`, `addressPill = 20dp`, `badge = 12dp`, `chip = 10dp`, `toast = 14dp`, `menu = 16dp`, `menuItem = 10dp`, `tabCount = 6dp`).

## Icons (`res/drawable/ic_rp_*.xml` & `ui/components/RpIcons.kt`)

- 26 Android Vector Drawables on a 24dp grid with 2px round-cap strokes, copied directly from the final desktop canvas boards (`browser/src/renderer/ui/lib/icons.ts`).
- Routers always use the 2-antenna router icon (`ic_rp_router`), never a grid.
- Directional icons (`ic_rp_arrow_forward`, `ic_rp_back`) set `android:autoMirrored="true"` for Arabic RTL.

## Components (`ui/components/`)

Every component includes `@Preview` composables for Light, Dark, and RTL:

1. `GlassBackground` — `bg` fill + two soft radial-gradient ambient blobs (`blobA` start-side, `blobB` end-side, mirrored in RTL; hidden on low-RAM devices).
2. `GlassSurface` — frosted panel with `glass` fill, 1dp `glassLine` border, and API 31+ `RenderEffect` (`BlurEffect`) on an oversized backing layer clipped to shape; falls back to solid `dialog` fill with no blur below API 31 or when `ActivityManager.isLowRamDevice` is true.
3. `AddressPill` — rounded glass pill with `LOCAL` (accent shield) or `TLS 1.0` (warn shield) badge + address or muted placeholder, with LTR text direction for URLs/IPs.
4. `LoadingLine` — 2dp top-bar edge progress bar in `accent` with a soft glow and feathered leading edge, switching to `bad` on error, filling start-to-end in RTL.
5. `IpChip` — quick-pick IPv4 chip with accent clock icon when `isRecent = true`, tabular numerals, LTR text direction, and 48dp minimum touch target.
6. `StatusDot` — `Online` (`ok`), `Offline` (`off`), and `Checking…` (`muted`) dot + bold label.
7. `RouterTile` — 2-column mobile grid card with `StatusDot`, top-end `⋯` button (48dp touch target), router art slot with neutral `floor` shadow only (no purple glow; defaults to `RpIcons.Router`), name, tabular IPv4, divider, and key/unlocked-padlock sign-in footer.
8. `PrimaryButton`, `SecondaryButton`, `DangerButton` — desktop button hierarchy resized to 48dp minimum touch height.
9. `ToastPill` — floating `dialog` pill with `glassLine` border, polite live region semantics, and 8dp `Ok`/`Bad`/`Warn`/`Info` dot.
10. `BottomSheetMenuContainer`, `BottomSheetMenuItem`, `BottomSheetMenuDivider`, `BottomSheetThemeRow` — mobile bottom-sheet equivalent of desktop's `⋮` and router `⋯` menus, including the 3-swatch Theme row (`Graphite`, `Midnight`, `Violet`) and 48dp row targets.
11. `TabCountButton` — Chrome-for-Android-style 22dp 2px-stroke rounded square showing open tab count inside a 48dp touch target.

## Screenshot Verification & Known Differences from Desktop

- **Tooling:** Roborazzi (`1.79.0`) + Robolectric (`4.18.1`, native graphics mode, API 35, `360dp×800dp` xhdpi). Reference PNGs are committed under `mobile-app/app/src/test/snapshots/` (28 snapshots covering every component in Light + Dark, low-RAM solid fallback, unified gallery, and real `ar-rEG-ldrtl` Arabic RTL locale).
- `./gradlew testDebugUnitTest` verifies against the committed PNGs automatically (`roborazzi.test.verify=true`). Pass `-Droborazzi.test.record=true` to intentionally update snapshots.
- **Side-by-side comparison pass** against a headless-rendered snapshot of the final desktop boards caught and resolved:
  - An inset vignette box inside dark `GlassSurface` cards caused by `BlurEffect` blurring transparent outside pixels inward and `Modifier.shadow` bleeding behind 5%-alpha dark glass (fixed by drawing the blurred backing layer oversized by `blurPx` inside the clipped card and restricting native elevation shadow to opaque solid fallback).
  - An overly pronounced round dot at the tip of `LoadingLine` (replaced with a sleek 6dp feathered leading edge + soft vertical glow).
  - Outer margin clipping in previews/tests when `.padding()` was passed to `GlassBackground` (added `contentPadding: PaddingValues` to `GlassBackground`).
  - Tight horizontal spacing in `AddressPill` at 360dp (tightened internal spacing so `192.168.1.250` fits untruncated alongside Back, `TabCountButton`, and `⋮`).

### Known Differences from Desktop

1. **Backdrop blur (`RenderEffect` vs CSS `backdrop-filter`):** Android's `RenderEffect.createBlurEffect` operates on a composable's own layer rather than sampling arbitrary views behind it. `GlassBackground` renders pre-softened ambient radial blobs across API 24–36, and `GlassSurface` layers its translucent `glass` tint + API 31+ `BlurEffect` over that ambient canvas (solid `dialog` fallback on API < 31 and low-RAM devices). Visually this reads like the same frosted glass over the ambient canvas without adding a heavy third-party blur pipeline, though dynamic scrolling content directly behind a floating glass bar will not be real-time Gaussian-blurred.
2. **Touch targets & spacing for 360dp phones:** Interactive controls (`PrimaryButton`, `SecondaryButton`, `IpChip`, `AddressPill`, `BottomSheetMenuItem`, `TabCountButton`, `RouterTile` `⋯`) enforce Android's ≥ 48dp minimum touch target height while preserving compact visual pills (e.g., 36dp visual `IpChip` centered in a 48dp hit box, 40dp visual `AddressPill` in a 48dp hit box).
3. **Typography scale:** Heading sizes step down from desktop 38–44px to 28–30sp (`displaySmall`/`headlineLarge`) and 24sp (`headlineMedium`) to avoid awkward line wraps on 360dp phones while keeping exact desktop weights (800/700/600/500/400) and tight negative tracking.
4. **Menus as bottom sheets & tab-count button:** Desktop floating popovers and tab strips become `BottomSheetMenu*` components (with drag handle and 48dp rows, minus desktop keyboard shortcuts) and `TabCountButton`, per `docs/mobile/design-brief.md`.
5. **Default `RouterTile` art:** Until M2 screen wiring supplies the WebP/turntable router images, `RouterTile`'s default `routerImage` slot displays the 2px-stroke `RpIcons.Router` icon over the neutral floor shadow.

## APK Size Impact

- Baseline `app-release.apk` (before M2): **1,687,863 bytes** (1.61 MiB).
- Post-M2 `app-release.apk` (while `MainActivity` still hosts `DebugScreen`, so R8 + resource shrinker strips unreferenced theme/font resources): **1,693,636 bytes** (1.62 MiB, +5,773 bytes / +5.6 KiB).
- Bundled Plus Jakarta Sans static TTFs (`400`–`800`, 5 files in `res/font/`): **316,860 bytes (309.4 KiB)** raw, **158,973 bytes (155.2 KiB)** APK-deflated once referenced by M2 screens — well within the ≤ 10–12 MB APK budget (`android-plan.md` §10).
