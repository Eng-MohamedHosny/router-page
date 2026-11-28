# P-3D: the 3D router on Android (2026-11-28)

## What it does
- `Router3DView` / `Router3DEngine` / `Router3DPage`: the desktop's three.js glb router in a locked-down WebView (app assets only, no network, files or storage).
- One WebView, handed from screen to screen, paused when off screen. Still pictures on low-RAM phones and without WebGL.
- Splash D/F/DF reworked to land in the start hero (DF is the default); also used on Loading. Assets in `assets/r3d/`, copied by `tools/copy-r3d.mjs`.
- Also: diagnostics label wrap fix, Windows-app router icons. Screenshots: `p3d/start-light.png`, `p3d/splash-mid.png`.

## RAM, idle start page (rp-api36, headless, swiftshader, release APKs, ~15 s after launch)
Main = `d67ac58`, built fresh. Total PSS in MB (KB / 1024); swap PSS not included.

| | App process | WebView renderer | Sum |
|---|---|---|---|
| main | 76.5 | 8.4 | 84.8 |
| P-3D | 107.9 | 108.7 | 216.6 |
| delta | +31.5 | +100.3 | **+131.8** |

- Swap PSS (app / renderer): main 0.4 / 3.4, P-3D 0.9 / 2.4.
- Main already has a small renderer on the start page. `Graphics` reads 0 on this emulator, so a real GPU's memory is not counted.
- **Low-RAM still path: not measured.** There is no debug switch, and the AVD (Play Store image) has no root to set `ro.config.low_ram`. By the code it creates no 3D WebView.

## APK size
- Release: main 2,788,528 B -> P-3D 3,515,911 B (**+727,383 B**, about +0.73 MB).
- Debug: P-3D 18,394,671 B.

## Tests
- Debug + release builds pass. Merge of `t3/ab74dc9c` had no conflicts.
- Targeted JVM tests with Roborazzi verify: **153/153**, 0 skipped. Nothing re-recorded in this run.
  Classes: `ui.app.*`, `Router3D*`, `ScreensA*`, `Settings`, `Sheets`, `SplashHandoff`, `Components` + `RtlComponents`.
- Not run: the rest of the JVM suite, `SignInFlowTest`, `AuthGateFlowTest`.
- Emulator: splash lands on start; a drag turns the router both ways; crash buffer empty.

## Known limits
- The idle start page costs about 132 MB more. Only `isLowRamDevice` phones (or no WebGL) get stills, so a 2-3 GB phone without that flag pays it.
- Startup on the emulator: a blank frame for about 1-1.5 s between the system splash and the glass card, with `Choreographer: Skipped frames`.
  In 1 of 2 normal-speed recordings the router-in-card and flight phase never showed (card, then start page).
  With animator scale x5 the whole sequence is correct. Main's splash was not recorded, and no real phone was tried.

## P-3D polish (WIP, cut off by a PC shutdown, 2026-11-28)
Done:
- Still picture when low-RAM device, `totalMem` under 3 GiB, or no WebGL (`Router3DSupport.useStill`, `Router3DSupportTest`).
  Debug only, to force it: `adb shell setprop log.tag.RpStill3D VERBOSE`, then restart the app.
- RAM trim: model textures decoded at 512 px max (`pace.js`). Pixel ratio was already capped at 1.5; antialias kept.
  The WebView is still destroyed 400 ms after the last slot goes (`Router3DViewTest`).
- Splash: glass pane and name from the first frame; start page and WebView are made after it; the clock then
  advances at most 50 ms per frame, so the flight cannot be skipped. The poster stands in until WebGL draws,
  then fades out (150 ms). No `AppActivity` or theme change needed.
- Targeted tests 88/88 (before a last first-frame letter-spacing tweak; DF + hand-off tests passed again after it).
  Debug and release builds pass. New snapshots `m1b_splash_df_first_frame_*`.

Left (nothing below is verified on a device):
1. Revyl (app "Router Page", `d60b4d3f-6c38-46c7-8912-430821ed6d9c`, builds `p3d-after-debug`, `p3d-after-release`,
   `p3d-before-release` = 8804e83, uploaded): start a session, record the splash 3 times at normal speed,
   drag the router, check the textures look unchanged, save small frames to `p3d/`, stop the session.
2. RAM on the idle start page, before and after release builds. `revyl device perf` shows app RSS and system
   memory only (not the renderer's PSS); `dumpsys meminfo` needs a local emulator.
3. Append the results and the splash verdict here.
