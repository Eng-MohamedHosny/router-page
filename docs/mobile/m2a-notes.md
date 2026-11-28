# M2 screens, part A (Android)

Boards M1, M1b, M3, M3b, M4, M5, M6 and M7 from `design-handoff/project`, built 1 px = 1 dp, English only.
All screens are stateless: an immutable UI state plus callbacks, with no ViewModel, I/O or navigation.
Nothing is wired yet, `MainActivity` still shows `DebugScreen`.

## Screens (`ui/screens/`)

| Board | Composable | State | Callbacks |
|---|---|---|---|
| M3 start / new tab | `start.StartScreen` (360x800 and 320x640 sizes) | `StartUiState` (`AddressChip`, `StartRouter`) | `StartCallbacks` |
| M3 router view, M4 "Reloaded" | `topbar.RouterViewScreen(…) { page }` | `RouterViewUiState` (`LegacyStripState`) | `RouterViewCallbacks` |
| M4 tab switcher | `tabs.TabsScreen` | `TabsUiState` (`TabCardUi`, `TabKind`) | `TabsCallbacks` |
| M5 My routers, search, menu sheet | `routers.RoutersScreen` | `RoutersUiState` (`RouterCardUi`) | `RoutersCallbacks`, `RouterMenuAction` |
| M6 add / edit | `addedit.AddEditScreen` | `AddEditUiState` | `AddEditCallbacks` |
| M7 loading | `loading.LoadingScreen` | `LoadingUiState` (`LoadingStep`, `StepStatus`) | `LoadingCallbacks` |
| M7 "Sign in to …?" | `loading.SignInPromptScreen` / `SignInPromptSheet` | `SignInPromptUiState` | `SignInPromptCallbacks` |
| M7 HTTP 401 | `loading.HttpAuthScreen` / `HttpAuthDialog` | `HttpAuthUiState` | `HttpAuthCallbacks` |
| M7 toasts | `loading.ToastStack` | `List<RouterToast>` | `onEdit` |
| M1b splash | `splash.SplashScreen` / `SplashFrame` | `SplashConcept`, time 0..1 | `onFinished` |

The shared pieces are new files in `ui/components/`: `BoardStyle`, `BoardIcons` (the boards' SVG paths),
`BoardTopBar`, `BoardControls` and `RouterImage`. The foundation components (`AddressPill`, `RouterTile`,
`TabCountButton`, `ToastPill`, `LoadingLine`, …) are unchanged, so their call sites and snapshots still hold.
The part-A screens don't use them.

M1 icon and splash are resources: `mipmap-*/ic_launcher*`, `drawable/ic_launcher_*`, `drawable/splash_*`,
`values*/colors_screens_a.xml`, `values*/themes_screens_a.xml`. The manifest sets `icon`, `roundIcon` and
`Theme.RouterPage.Splash`.

## The two owner switches (decided 2026-11-28, built in M2-wire)

- Splash concept: `DefaultSplashConcept` in `ui/screens/splash/SplashScreen.kt` is `DF` (F's opening, D's
  ending). D and F stay selectable in debug builds (Settings > Appearance).
- Light tab-count button: option 1 (`Mirror`) is final. Dark ignores it.

## For the wiring task

- Call `setTheme(…)` with a plain theme before `super.onCreate`. Until then the splash drawable stays as the
  window background behind the app; it is covered, but can show during a resize.
- Back gestures for the sheets, dialog and Add/Edit are the caller's (`BackHandler`).
- Screens apply the status bar, navigation bar and IME insets themselves; don't pad them again.
- `AddEditUiState.password` and `HttpAuthUiState.password` are `String`s (their `toString` hides them);
  convert to `CharArray` for the vault and clear the state afterwards.
- `RoutersUiState.routers` is already filtered by `query`; `savedCount` is the unfiltered count.
- `TabCardUi.thumbnail` null draws the board's mock page.
- `LoadingUiState.steps` should hold only the steps that open really has (no security step over HTTP).

## Verification

- `ScreensAScreenshotTest` (light and dark) and `ScreensABrandScreenshotTest`; PNGs in
  `mobile-app/app/src/test/snapshots/screens_a/`.
- Each was compared side by side with its board frame, rendered locally from the `.dc.html` source in
  headless Chrome (dark = the board's `swap` prop). Positions match to about 1 dp.

## APK size

`app-release.apk` is **1,833,904 bytes** (1.75 MiB). The screens aren't reachable from `MainActivity` yet, so
R8 and the resource shrinker drop them along with the router pictures and fonts; today's APK holds only the
launcher icon and splash on top of the previous code. Wiring will add about 153 KB of router pictures, about
155 KB of fonts (deflated, per the M2 foundation notes) and the screen code.

## Remaining differences

1. **Backdrop blur** (`backdrop-filter`): Compose can't blur what is behind a surface. The bar, cards, search
   field and sheets use their translucent fill only, so content under the bar is not blurred.
2. **Scrim blur** (3 px): the page behind a sheet or dialog is blurred itself, on API 31+ only.
3. **Box shadows and glows** use `BlurMaskFilter`: API 28+ only. Low-RAM phones also drop card shadows and
   the background blobs, and use the solid `dialog` fill.
4. **3D routers are stills.** TODO: pre-rendered turntable and LED wake-up frames (plan §8).
   - The start hero is fitted into the 300x190 slot. Its framing could not be compared, because the
     `glb:rezus` model script is not in the export.
   - The loading router is inset so its LEDs sit where the board's 3D render has them. No LED steps yet.
5. **Tab count in light** is M3b option 1 everywhere; the M3–M7 light frames draw the older blue outline.
6. **Launcher icon** follows the board's layer spec (mark 55.2 dp of 108), so on a phone it fills about 77 % of
   the mask. The board's "Launcher masks" previews show about 55 %. For the preview size, change `scale 2.3 /
   translate 26.4` to `1.66 / 34.1` in `ic_launcher_foreground.xml` and `ic_launcher_monochrome.xml`.
7. **System splash:** no background blobs; the tile shadow is a radial gradient. Android 12+ places the
   "Router Page" wordmark itself (branding area), not exactly 48 dp from the bottom.
8. **Splash concepts** play the board's 4.2 s cycle in 1.4 s (DF: 1.5 s). D and DF now end on the start page's
   own geometry (see `m2wire-notes.md`), so the router does not jump; E and F keep the board's positions.
9. **Text** is rasterised by Android: line rounding differs by under 1 dp, and lines can break differently at a
   hyphen ("Wi-Fi").
10. **Touch targets** keep the board sizes, some below 48 dp (chips 36, tab ✕ 38, strip ✕ 32, switches 26–28).
11. **Router page and tab thumbnails** in the screenshots are test stand-ins.
12. **Choices where the boards are silent:** "Forget saved sign-in" shows only for a router with one; the
    silent sign-in card shows while Remember is on and `showSilentOption` is true; tablets cap the start card
    at 420 dp.
13. **Arabic:** no strings or snapshots (owner). Layouts use start/end and mirror the arrows.
